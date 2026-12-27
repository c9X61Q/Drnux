package dev.drnux

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.DataInputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.SimpleFileVisitor
import java.nio.file.FileVisitResult
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.PosixFilePermission
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.archivers.tar.TarConstants

/** Versioned tar.gz with a manifest followed by paths relative to fs/. */
internal object GuestBackup {
    private const val MANIFEST = "drnux-backup"
    private const val END = "drnux-backup-complete"
    private const val MAX_ENTRIES = 500_000
    private const val MAX_BYTES = 16L * 1024 * 1024 * 1024
    private val transientPaths = setOf("proc", "dev", "sys", "run")
    private val modes = PosixFilePermission.entries

    internal data class Info(val name: String, val distro: Distro, val session: Session,
                             val pending: Boolean, val zoom: Int) {
        init {
            require(name.isNotBlank() && name.length <= 32 && name.none(Char::isISOControl)) { "备份的容器名称无效" }
            require(distro.supports(session) && (!pending || session != Session.SHELL)) { "备份的容器配置无效" }
            require(zoom in Scale.steps) { "备份的缩放比例无效" }
        }
    }

    fun write(guest: Guest, zoom: Int, stream: OutputStream, tick: () -> Unit) {
        val info = Info(guest.name, guest.distro, guest.session, guest.pending.exists(), zoom)
        val root = guest.root.toPath()
        check(Files.isDirectory(root, NOFOLLOW_LINKS)) { "容器根目录无效" }
        val manifest = with(info) { listOf("1", name, distro.name, session.name, pending.toString(), zoom.toString()) }
            .joinToString("\n", postfix = "\n").toByteArray()
        val buffer = ByteArray(65536)
        TarArchiveOutputStream(GZIPOutputStream(BufferedOutputStream(stream), 65536), Charsets.UTF_8.name()).use { tar ->
            tar.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX)
            tar.setBigNumberMode(TarArchiveOutputStream.BIGNUMBER_POSIX)
            tar.setAddPaxHeadersForNonAsciiNames(true)
            tar.putArchiveEntry(TarArchiveEntry(MANIFEST).apply { size = manifest.size.toLong() })
            tar.write(manifest)
            tar.closeArchiveEntry()
            var entries = 0
            var bytes = 0L
            fun add(path: Path, attrs: BasicFileAttributes, kind: Byte) {
                tick()
                val name = root.relativize(path).toString()
                relative(name)
                require(++entries <= MAX_ENTRIES && attrs.size() <= MAX_BYTES - bytes) { "容器超出备份格式大小限制" }
                val entry = TarArchiveEntry("fs/" + name + if (attrs.isDirectory) "/" else "", kind)
                if (attrs.isSymbolicLink) entry.linkName = Files.readSymbolicLink(path).toString().also(::linkTarget)
                else entry.mode = toMode(Files.getPosixFilePermissions(path, NOFOLLOW_LINKS))
                entry.setModTime(attrs.lastModifiedTime().toMillis())
                if (attrs.isRegularFile) { entry.size = attrs.size(); bytes += entry.size }
                tar.putArchiveEntry(entry)
                if (attrs.isRegularFile) {
                    Files.newInputStream(path, NOFOLLOW_LINKS).use { input ->
                        var left = entry.size
                        while (left > 0) {
                            tick()
                            val n = input.read(buffer, 0, minOf(left, buffer.size.toLong()).toInt())
                            check(n >= 0) { "备份期间有文件发生变化" }
                            tar.write(buffer, 0, n)
                            left -= n
                        }
                        check(input.read() == -1) { "备份期间有文件发生变化" }
                    }
                }
                tar.closeArchiveEntry()
            }
            Files.walkFileTree(root, object : SimpleFileVisitor<Path>() {
                override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                    if (dir == root) return FileVisitResult.CONTINUE
                    if (dir.parent == root && dir.fileName.toString() in transientPaths) return FileVisitResult.SKIP_SUBTREE
                    add(dir, attrs, TarConstants.LF_DIR)
                    return FileVisitResult.CONTINUE
                }
                override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                    if (file.parent != root || file.fileName.toString() !in transientPaths) {
                        if (attrs.isRegularFile) add(file, attrs, TarConstants.LF_NORMAL)
                        if (attrs.isSymbolicLink) add(file, attrs, TarConstants.LF_SYMLINK)
                    }
                    return FileVisitResult.CONTINUE
                }
            })
            tar.putArchiveEntry(TarArchiveEntry(END))
            tar.closeArchiveEntry()
        }
    }

    fun read(stream: InputStream, root: File, tick: () -> Unit): Info {
        check(root.mkdir()) { "无法创建恢复目录" }
        val base = root.toPath()
        val directories = mutableListOf<Pair<Path, TarArchiveEntry>>()
        val links = mutableListOf<Pair<Path, String>>()
        val seen = HashSet<String>()
        GZIPInputStream(BufferedInputStream(stream), 65536).use { gzip ->
            val bounded = HeaderBudget(gzip)
            TarArchiveInputStream(bounded, Charsets.UTF_8.name()).use { tar ->
                val first = tar.nextEntry
                require(first != null && first.name == MANIFEST && first.isCheckSumOK && first.isFile && !first.isSparse && first.size in 1..1024) { "不是 Drnux 备份文件" }
                val manifest = ByteArray(first.size.toInt()).also { DataInputStream(tar).readFully(it) }
                val lines = manifest.decodeToString(throwOnInvalidSequence = true).trimEnd('\n').split('\n')
                require(lines.size == 6 && lines[0] == "1") { "不支持此备份版本" }
                val info = Info(lines[1], Distro.valueOf(lines[2]), Session.valueOf(lines[3]), lines[4].toBooleanStrict(), lines[5].toInt())
                val buffer = ByteArray(65536)
                var bytes = 0L
                while (true) {
                    tick()
                    bounded.header()
                    val entry = checkNotNull(tar.nextEntry) { "备份缺少结束标记" }
                    if (entry.name == END) {
                        require(entry.isCheckSumOK && entry.isFile && entry.size == 0L && tar.nextEntry == null) { "备份结束标记无效" }
                        break
                    }
                    bounded.body()
                    require(!entry.isSparse && entry.name.startsWith("fs/") && entry.size in 0..(MAX_BYTES - bytes)) { "备份中有不支持的条目" }
                    val name = entry.name.removePrefix("fs/").let { if (entry.isDirectory) it.removeSuffix("/") else it }
                    val parts = relative(name)
                    require(parts.first() !in transientPaths && seen.add(name) && seen.size <= MAX_ENTRIES) { "备份目录无效或包含重复路径" }
                    val path = base.resolve(name)
                    // Require parents to be declared directories. Links stay absent until all data is written.
                    require(Files.isDirectory(path.parent, NOFOLLOW_LINKS)) { "备份条目的父目录无效" }
                    when {
                        entry.isDirectory && entry.size == 0L -> { Files.createDirectory(path); directories.add(path to entry) }
                        entry.isSymbolicLink && entry.size == 0L -> links.add(path to entry.linkName.also(::linkTarget))
                        entry.isFile && !entry.isLink -> {
                            Files.newOutputStream(path, java.nio.file.StandardOpenOption.CREATE_NEW, java.nio.file.StandardOpenOption.WRITE).use { out ->
                                var left = entry.size
                                while (left > 0) {
                                    tick()
                                    val n = tar.read(buffer, 0, minOf(left, buffer.size.toLong()).toInt())
                                    check(n >= 0) { "备份文件被截断" }
                                    out.write(buffer, 0, n)
                                    left -= n
                                }
                            }
                            bytes += entry.size
                            attributes(path, entry)
                        }
                        else -> error("备份中有不支持的条目")
                    }
                }
                // Consume the gzip trailer to check its integrity and reject extra payload.
                require(gzip.read() == -1) { "备份尾部有额外数据" }
                for ((path, target) in links) { tick(); Files.createSymbolicLink(path, Paths.get(target)) }
                for ((path, entry) in directories.asReversed()) { tick(); attributes(path, entry) }
                return info
            }
        }
    }

    private class HeaderBudget(input: InputStream) : FilterInputStream(input) {
        private var left: Long? = 64L * 1024
        fun header() { left = 64L * 1024 }
        fun body() { left = null }
        private fun allowed(size: Long): Long {
            val budget = left ?: return size
            if (budget <= 0) throw IOException("备份条目头过大")
            return minOf(size, budget)
        }
        private fun used(n: Long) { if (n > 0) left = left?.minus(n) }
        override fun read(): Int {
            allowed(1)
            return super.read().also { if (it >= 0) used(1) }
        }
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            return super.read(b, off, allowed(len.toLong()).toInt()).also { used(it.toLong()) }
        }
        override fun skip(n: Long): Long = super.skip(allowed(n)).also { used(it) }
    }

    private fun relative(name: String) = name.split('/').also { parts ->
        require(name.length <= 4096 && parts.size <= 128 && parts.none { it.isEmpty() || it == "." || it == ".." || '\u0000' in it }) {
            "备份路径无效"
        }
    }

    private fun linkTarget(target: String) {
        require(target.isNotEmpty() && target.length <= 4096 && '\u0000' !in target) { "备份的符号链接无效" }
    }

    private fun attributes(path: Path, entry: TarArchiveEntry) {
        // Preserve permission bits, without restoring setuid, setgid, ownership or capabilities.
        Files.setLastModifiedTime(path, entry.lastModifiedTime)
        // Android stores the guest under one app UID. Keep owner access for maintenance.
        val mode = entry.mode or (if (entry.isDirectory) 448 else 384)
        Files.setPosixFilePermissions(path, modes.filterIndexed { i, _ -> mode and (1 shl (8 - i)) != 0 }.toSet())
    }

    private fun toMode(permissions: Set<PosixFilePermission>) = modes.foldIndexed(0) { i, bits, permission ->
        if (permission in permissions) bits or (1 shl (8 - i)) else bits
    }
}
