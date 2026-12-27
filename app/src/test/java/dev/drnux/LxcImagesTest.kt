package dev.drnux

import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test

class LxcImagesTest {
    private val os = Distro.DEBIAN
    private val index = "/meta/1.0/index-system"
    private val path = "/images/debian/trixie/arm64/default/20261226_05:24/"
    private val expectedHash = "b248305d02b7d3cfe251f5776b67cf80f4cc82f37df8dd4add8666a914455e92"
    private val key = File("src/main/assets/lxc-images.asc").readBytes()
    private val names = listOf("index-system", "index-system.asc", "SHA256SUMS", "SHA256SUMS.asc")
    private fun sample(name: String) = javaClass.getResourceAsStream("/lxc/$name")!!.use { it.readBytes() }

    @Test fun selectsNewestMatchingArchitectureAndRejectsUnexpectedPaths() {
        val header = "debian;trixie;arm64;default;"
        val good = "${header}20260816_07:12;/images/debian/trixie/arm64/default/20260816_07:12/"
        val old = good.replace("20260816", "20260815")
        val newerCloud = good.replace("20260816", "20260817").replace("default", "cloud")
        val newerAmd = good.replace("20260816", "20260817").replace("arm64", "amd64")
        val badPath = "${header}20260817_07:12;https://foreign.example/"
        val wrongRelease = good.replace("20260816", "20260817").replace("trixie", "bookworm")
        assertEquals(good.substringAfterLast(';'), LxcImages.findSnapshot(os,
            listOf(good, old, newerCloud, newerAmd, badPath, wrongRelease).joinToString("\n")))
        assertThrows(IOException::class.java) { LxcImages.findSnapshot(os, newerCloud) }
    }

    @Test fun verifiesRealIndexAndManifestAndBuildsTmoeMirrorUrls() {
        val snapshot = LxcImages(key, catalogHttp()).resolve(os, null)
        assertEquals(path, snapshot.path)
        assertEquals(expectedHash, snapshot.hash)
        assertEquals(listOf(
            "https://mirrors.bfsu.edu.cn/lxc-images${path}rootfs.tar.xz",
            "https://mirrors.tuna.tsinghua.edu.cn/lxc-images${path}rootfs.tar.xz",
            "https://images.linuxcontainers.org${path}rootfs.tar.xz"
        ), snapshot.sources.map { it.toString() })
    }

    @Test fun changedMetadataNeverReachesMirrorDownload() {
        for (file in names) {
            val client = catalogHttp { name, data ->
                if (name == file) data.also { it[it.size / 2] = 63 } else data
            }
            assertThrows(file, IOException::class.java) { LxcImages(key, client).resolve(os, null) }
        }
    }

    @Test fun fallsBackToTmoeCatalogWhenUpstreamIsUnreachable() {
        val requests = mutableListOf<String>()
        val client = catalogHttp().newBuilder().apply {
            interceptors().add(0, okhttp3.Interceptor { chain ->
                val host = chain.request().url.host
                requests.add(host)
                if (host == "images.linuxcontainers.org") throw IOException("offline")
                chain.proceed(chain.request())
            })
        }.build()
        assertEquals(expectedHash, LxcImages(key, client).resolve(os, null).hash)
        assertEquals(listOf("images.linuxcontainers.org") + List(4) { "mirrors.tuna.tsinghua.edu.cn" }, requests)
    }

    @Test fun rejectsMissingOrDuplicateChecksums() {
        val sum = "$expectedHash  rootfs.tar.xz"
        assertEquals(expectedHash, LxcImages.rootHash("$sum\n"))
        assertThrows(IOException::class.java) { LxcImages.rootHash("$sum\n$sum") }
        assertThrows(IOException::class.java) { LxcImages.rootHash(sum.replace("rootfs", "foobar")) }
    }

    @Test fun signedCacheCanBeReusedAndRejectsDamagedMetadata() = withCache { cache ->
        val file = File(cache, "snapshot")
        val offline = OkHttpClient.Builder().addInterceptor { error("must not use network") }.build()
        val snapshot = LxcImages(key, catalogHttp()).resolve(os, null)
        snapshot.save(file)
        val local = LxcImages(key, offline)
        assertEquals(expectedHash, local.cached(os, file)?.hash)
        assertNull(local.cached(Distro.ALPINE, File(cache, "missing")))
        val bytes = file.readBytes()
        file.writeBytes(bytes.copyOf(bytes.size - 12))
        assertNull(local.cached(os, file))
        file.outputStream().use { stream -> DataOutputStream(stream).writeInt(Int.MAX_VALUE) }
        assertNull(local.cached(os, file))
    }

    @Test fun resolvesAgainAfterSnapshotRolls() = withCache { cache ->
        // Construct a previous snapshot object to exercise catalog replacement without a network clock.
        val older = LxcImages.Snapshot(path.replace("20261226", "20261225"), "0".repeat(64), emptyList())
        val current = LxcImages(key, catalogHttp()).resolve(os, older)
        assertEquals(path, current.path)
        assertEquals(expectedHash, current.hash)
        val record = File(cache, "document")
        current.save(record)
        val requests = mutableListOf<String>()
        val catalog = LxcImages(key, catalogHttp { name, bytes -> requests.add(name); bytes })
        assertEquals(current.path, catalog.resolve(os, catalog.cached(os, record)).path)
        assertEquals(names.take(2), requests)
    }

    @Test fun deploysVerifiedRealImageFromCacheWithoutNetwork() {
        val source = File("../.work/tmoe-sources/debian/rootfs.tar.xz")
        org.junit.Assume.assumeTrue(source.isFile)
        withCache { cache ->
            val snapshot = LxcImages(key, catalogHttp()).resolve(os, null)
            snapshot.save(File(cache, "${os.name}.lxc"))
            val local = File(cache, "${snapshot.hash}.tar.xz")
            try { Files.createLink(local.toPath(), source.toPath().toAbsolutePath()) }
            catch (_: IOException) { source.copyTo(local) }
            val offline = OkHttpClient.Builder().addInterceptor { error("validated cache should skip network") }.build()
            val stages = mutableListOf<String>()
            val image = runBlocking { RootImage.cached(os, cache, key, offline) { _, stage -> stages.add(stage) } }
            assertEquals(local, image.file)
            assertEquals(expectedHash, image.hash)
            assertTrue(stages.last().startsWith("已使用本地镜像"))
        }
    }

    private fun catalogHttp(edit: (String, ByteArray) -> ByteArray = { _, data -> data }) =
        OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            assertTrue(request.url.host in listOf("images.linuxcontainers.org", "mirrors.tuna.tsinghua.edu.cn", "mirrors.bfsu.edu.cn"))
            val name = when (request.url.encodedPath.removePrefix("/lxc-images")) {
                index -> "index-system"
                "$index.asc" -> "index-system.asc"
                "${path}SHA256SUMS" -> "SHA256SUMS"
                "${path}SHA256SUMS.asc" -> "SHA256SUMS.asc"
                else -> throw AssertionError(request.url.toString())
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(edit(name, sample(name)).toResponseBody()).build()
        }.build()

    private fun withCache(test: (File) -> Unit) {
        val cache = Files.createTempDirectory("lxc-image").toFile()
        try { test(cache) } finally { cache.deleteRecursively() }
    }
}
