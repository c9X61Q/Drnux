package dev.drnux

import java.io.*
import java.nio.file.Files
import java.nio.file.Paths
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.tukaani.xz.XZInputStream

/** Downloads and extracts LXC root filesystems with an authenticated digest. */
internal object RootImage {
    private const val MAX_IMAGE_BYTES = 384L * 1024 * 1024
    private val xzHeader = byteArrayOf(0xfd.toByte(), 0x37, 0x7a, 0x58, 0x5a, 0)
    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .followSslRedirects(false)
        .build()

    private class ImageWriteException(cause: IOException) : IOException("无法写入本地镜像文件", cause)
    private class RejectedRange : IOException("镜像源已更换文件或不支持续传")
    private class WrongImage : IOException("镜像 SHA-256 不匹配")
    private val imageLock = Mutex()
    private val contentRange = Regex("bytes ([0-9]+)-([0-9]+)/([0-9]+)")

    private data class Resume(val source: HttpUrl, val tag: String, val size: Long) {
        fun save(file: File) = file.writeText("$source\n$tag\n$size\n")
    }

    data class Image(val file: File, val hash: String)

    suspend fun cached(
        os: Distro, cache: File, key: ByteArray, http: OkHttpClient = client, progress: (Int, String) -> Unit
    ): Image = withContext(Dispatchers.IO) {
        imageLock.withLock {
            check(cache.mkdirs() || cache.isDirectory) { "无法创建镜像缓存目录" }
            val catalog = LxcImages(key, http)
            val record = File(cache, "${os.name}.lxc")
            val previous = catalog.cached(os, record)
            if (previous != null) {
                val file = File(cache, "${previous.hash}.tar.xz")
                if (file.isFile) {
                    progress(-1, "正在校验本地缓存\n${os.title}")
                    if (file.length() in 1..MAX_IMAGE_BYTES && sha256(file) { ensureActive() } == previous.hash) {
                        progress(100, "已使用本地镜像\n${os.title}")
                        return@withLock Image(file, previous.hash)
                    }
                    if (!file.delete()) throw IOException("无法清理损坏的镜像缓存")
                }
            }
            progress(-1, "正在读取并验证 LXC 镜像目录\n${os.title}")
            val snapshot = catalog.resolve(os, previous)
            ensureActive()
            snapshot.save(record)
            if (previous != null && snapshot.hash != previous.hash) {
                for (suffix in listOf(".part", ".resume")) File(cache, "${previous.hash}.tar.xz$suffix").delete()
            }
            val target = File(cache, "${snapshot.hash}.tar.xz")
            download(os.title, snapshot.sources, snapshot.hash, target, http, progress)
            Image(target, snapshot.hash)
        }
    }

    internal suspend fun download(
        title: String, sources: List<HttpUrl>, hash: String, target: File,
        client: OkHttpClient, progress: (Int, String) -> Unit
    ) = withContext(Dispatchers.IO) {
        require(sources.isNotEmpty() && sources.all { it.isHttps })
        val partial = File(target.path + ".part")
        val metadata = File(target.path + ".resume")
        fun discardPartial() {
            for (file in listOf(metadata, partial)) {
                if (file.exists() && !file.delete()) throw IOException("无法清理未完成的镜像")
            }
        }

        if (target.isFile) {
            progress(-1, "正在校验本地缓存\n$title")
            if (target.length() in 1..MAX_IMAGE_BYTES && sha256(target) { ensureActive() } == hash) {
                discardPartial()
                progress(100, "已使用本地镜像\n$title")
                return@withContext
            }
            if (!target.delete()) throw IOException("无法清理损坏的镜像缓存")
        }
        if (metadata.exists() && partial.length() in 1..MAX_IMAGE_BYTES &&
            sha256(partial) { ensureActive() } == hash) {
            if (!partial.renameTo(target)) throw IOException("无法保存已校验的镜像")
            discardPartial()
            progress(100, "已恢复本地镜像\n$title")
            return@withContext
        }

        try {
            val previous = readResume(metadata, partial, sources)
            if (previous == null) discardPartial()
            progress(-1, "正在检测 $title 镜像源延迟")
            val candidates = byLatency(sources.filter { it != previous?.source }, client).let {
                if (previous == null) it else listOf(previous.source) + it
            }
            val failures = mutableListOf<String>()
            for ((index, source) in candidates.withIndex()) {
                val action = if (index == 0) "正在下载" else "已换源，正在重新下载"
                val status = "$action $title\n${source.host}（${index + 1}/${candidates.size}）"
                var resume = readResume(metadata, partial, sources)?.takeIf { it.source == source }
                var retried = false
                while (true) {
                    ensureActive()
                    val offset = if (resume == null) 0 else partial.length()
                    var stage = if (offset == 0L) status else "正在续传 $title\n${source.host}"
                    progress(-1, stage)
                    try {
                        val request = imageRequest(source)
                        if (resume != null) request.header("Range", "bytes=$offset-").header("If-Range", resume.tag)
                        client.newCall(request.build()).execute().use { response ->
                            val body = checkNotNull(response.body)
                            val size = when (response.code) {
                                200 -> body.contentLength()
                                206 -> validateRange(response, resume, offset)
                                416 -> if (resume != null) throw RejectedRange() else throw IOException("HTTP 416")
                                else -> throw IOException("HTTP ${response.code}")
                            }
                            if (size > MAX_IMAGE_BYTES) throw IOException("镜像超过大小限制")
                            val append = response.code == 206
                            if (!append) {
                                discardPartial()
                                if (offset > 0) {
                                    stage = "续传不可用，正在重新下载\n${source.host}"
                                    progress(-1, stage)
                                }
                            }
                            val tag = strongTag(response.header("ETag"))
                            var done = if (append) offset else 0L
                            var last = -1
                            val input = body.byteStream()
                            writeLocal { FileOutputStream(partial, append) }.use { output ->
                                if (!append && tag != null && size > 0) {
                                    writeLocal { Resume(source, tag, size).save(metadata) }
                                }
                                val buffer = ByteArray(131072)
                                while (true) {
                                    ensureActive()
                                    val count = input.read(buffer)
                                    if (count < 0) break
                                    done += count
                                    if (done > MAX_IMAGE_BYTES || (size >= 0 && done > size)) throw WrongImage()
                                    writeLocal { output.write(buffer, 0, count) }
                                    val percent = if (size > 0) (done * 100 / size).toInt().coerceAtMost(99) else -1
                                    if (last != percent) { progress(percent, stage); last = percent }
                                }
                            }
                            if (size >= 0 && done != size) throw IOException("镜像下载不完整")
                        }
                        progress(-1, "正在校验 $title 镜像")
                        if (sha256(partial) { ensureActive() } != hash) throw WrongImage()
                    } catch (error: ImageWriteException) {
                        throw error
                    } catch (error: IOException) {
                        if (error is WrongImage || error is RejectedRange) discardPartial()
                        val saved = readResume(metadata, partial, sources)?.takeIf { it.source == source }
                        if (!retried && (error is RejectedRange || (saved != null && partial.length() > offset))) {
                            resume = saved
                            retried = true
                            continue
                        }
                        failures.add("${source.host} · ${error.message ?: "连接失败"}")
                        break
                    }
                    ensureActive()
                    if (!partial.renameTo(target)) throw IOException("无法保存已校验的镜像")
                    discardPartial()
                    progress(100, status)
                    return@withContext
                }
            }
            throw IOException("$title 镜像下载失败\n${failures.joinToString("\n")}")
        } finally {
            // Keep only a prefix that can be tied to the same server representation.
            if (readResume(metadata, partial, sources) == null) discardPartial()
        }
    }

    private fun strongTag(value: String?) = value?.takeIf {
        it.length in 2..512 && it.first() == '"' && it.last() == '"' &&
            it.substring(1, it.lastIndex).all { c -> c in '!'..'~' && c != '"' }
    }

    private fun readResume(meta: File, part: File, sources: List<HttpUrl>): Resume? {
        if (!meta.isFile || meta.length() > 4096) return null
        val (url, tag, length) = try { meta.readLines().takeIf { it.size == 3 } ?: return null }
            catch (_: IOException) { return null }
        val source = sources.firstOrNull { it.toString() == url } ?: return null
        val size = length.toLongOrNull()?.takeIf { it in 1..MAX_IMAGE_BYTES } ?: return null
        if (part.length() !in 1 until size) return null
        return Resume(source, strongTag(tag) ?: return null, size)
    }

    private fun validateRange(response: Response, resume: Resume?, offset: Long): Long {
        if (resume == null || response.header("ETag") != resume.tag) throw RejectedRange()
        val parts = contentRange.matchEntire(response.header("Content-Range").orEmpty()) ?: throw RejectedRange()
        val (start, end, total) = parts.destructured
        val length = response.body?.contentLength() ?: -1L
        if (start.toLongOrNull() != offset || end.toLongOrNull() != resume.size - 1 ||
            total.toLongOrNull() != resume.size || (length >= 0 && length != resume.size - offset)) throw RejectedRange()
        return resume.size
    }

    private inline fun <T> writeLocal(action: () -> T): T = try {
        action()
    } catch (error: IOException) {
        throw ImageWriteException(error)
    }

    private suspend fun byLatency(sources: List<HttpUrl>, client: OkHttpClient): List<HttpUrl> = coroutineScope {
        val probeClient = client.newBuilder()
            .callTimeout(5, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()
        sources.map { source ->
            async {
                val request = imageRequest(source).header("Range", "bytes=0-${xzHeader.lastIndex}").build()
                val start = System.nanoTime()
                val latency = try {
                    probeClient.newCall(request).execute().use { response ->
                        val prefix = response.body?.source()
                        if ((response.code == 200 || response.code == 206) && prefix != null &&
                            prefix.request(xzHeader.size.toLong()) &&
                            prefix.readByteArray(xzHeader.size.toLong()).contentEquals(xzHeader)) {
                            System.nanoTime() - start
                        } else Long.MAX_VALUE
                    }
                } catch (_: IOException) { Long.MAX_VALUE }
                source to latency
            }
        }.awaitAll().sortedBy { it.second }.map { it.first }
    }

    private fun imageRequest(source: HttpUrl) = Request.Builder().url(source).header("Accept-Encoding", "identity")

    private inline fun sha256(image: File, checkActive: () -> Unit = {}): String {
        val digest = MessageDigest.getInstance("SHA-256")
        image.inputStream().use { input ->
            val buf = ByteArray(131072)
            while (true) {
                checkActive()
                val n = input.read(buf)
                if (n < 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().toHexString()
    }

    fun unpack(image: Image, root: File, progress: (Int) -> Unit) {
        check(sha256(image.file) == image.hash) { "镜像 SHA-256 不匹配" }
        image.file.inputStream().use { file ->
            var last = -1
            val source = object : BufferedInputStream(file,131072) {
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    val count = super.read(b,off,len)
                    val percent = (file.channel.position()*100/file.channel.size()).toInt()
                    if (last != percent) { progress(percent); last = percent }
                    return count
                }
            }
            XZInputStream(source,32768).use { xz -> extract(xz, root) }
        }
    }

    internal fun extract(stream: InputStream, root: File) {
        check(root.mkdir())
        fun relative(path: String): String {
            val name = path.removePrefix("./").trimEnd('/')
            if (name.isEmpty() && path == "./") return ""
            val parts = name.split('/')
            require(parts.none { it.isEmpty() || it == ".." || it == "." })
            return name
        }
        val symlinks = mutableListOf<Pair<File,String>>()
        val links = mutableListOf<Pair<File,File>>()
        val tar = TarArchiveInputStream(stream.buffered(131072))
        val buf = ByteArray(65536)
        while (true) {
            val entry = tar.nextEntry ?: break
            val path = relative(entry.name)
            if (path.isEmpty() || path.startsWith("dev/") || path.startsWith("proc/") ||
                path.startsWith("sys/") || path.startsWith("run/") ||
                path == "etc/resolv.conf" || path == "etc/machine-id") continue
            val file = File(root,path)
            file.parentFile!!.mkdirs()
            when {
                entry.isDirectory -> check(file.mkdir() || file.isDirectory)
                entry.isSymbolicLink -> symlinks.add(file to entry.linkName)
                entry.isLink -> {
                    val target = relative(entry.linkName)
                    check(target.isNotEmpty())
                    links.add(file to File(root, target))
                }
                entry.isFile -> {
                    check(file.createNewFile())
                    file.outputStream().use { out ->
                        while (true) {
                            val n = tar.read(buf)
                            if (n < 0) break
                            out.write(buf,0,n)
                        }
                    }
                    if (entry.mode and 73 != 0) check(file.setExecutable(true,true))
                }
            }
        }
        // Resolve hardlinks while all ancestors are still real directories.
        for ((file,target) in links) {
            check(target.isFile)
            try { Files.createLink(file.toPath(),target.toPath()) }
            catch (_: IOException) {
                target.copyTo(file)
                if (target.canExecute()) check(file.setExecutable(true,true))
            }
        }
        for ((file,target) in symlinks) Files.createSymbolicLink(file.toPath(),Paths.get(target))
    }
}
