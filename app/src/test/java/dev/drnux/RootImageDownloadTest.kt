package dev.drnux

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.BufferedSource
import org.junit.Assert.*
import org.junit.Test

class RootImageDownloadTest {
    private val header = byteArrayOf(0xfd.toByte(), 0x37, 0x7a, 0x58, 0x5a, 0)
    private val contents = header + byteArrayOf(1, 2, 3, 4)
    private val hash = MessageDigest.getInstance("SHA-256").digest(contents).toHexString()

    @Test fun probesInParallelAndStartsWithLowestLatency() = runBlocking {
        val attempts = mutableListOf<String>()
        val firstProbe = CountDownLatch(1)
        val secondProbe = CountDownLatch(1)
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val host = request.url.host
            if (request.header("Range") != null) {
                assertEquals("bytes=0-5", request.header("Range"))
                if (host == "slow.example") {
                    firstProbe.countDown()
                    assertTrue(secondProbe.await(2, TimeUnit.SECONDS))
                    Thread.sleep(100)
                } else {
                    assertTrue(firstProbe.await(2, TimeUnit.SECONDS))
                    secondProbe.countDown()
                }
                response(request, 206, header.toResponseBody())
            } else {
                attempts.add(host)
                response(request, 200, contents.toResponseBody())
            }
        }.build()
        withTarget { target ->
            RootImage.download("Linux", sources("slow", "fast"), hash, target, client) { _, _ -> }
            assertEquals(listOf("fast.example"), attempts)
            assertArrayEquals(contents, target.readBytes())
        }
    }

    @Test fun rejectsTruncatedAndCorruptDownloadsThenTriesAnUnprobedSource() = runBlocking {
        val attempts = mutableListOf<String>()
        val progress = mutableListOf<Pair<Int, String>>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val host = request.url.host
            if (request.header("Range") != null) {
                when (host) {
                    "corrupt.example" -> Thread.sleep(150)
                    "valid.example" -> return@addInterceptor response(request, 416, "".toResponseBody())
                }
                response(request, 206, header.toResponseBody())
            } else {
                attempts.add(host)
                val body = when (host) {
                    "short.example" -> object : ResponseBody() {
                        private val prefix = header.toResponseBody()
                        override fun contentLength() = contents.size.toLong()
                        override fun contentType() = null
                        override fun source(): BufferedSource = prefix.source()
                    }
                    "corrupt.example" -> (header + byteArrayOf(0, 0, 0, 0)).toResponseBody()
                    else -> contents.toResponseBody()
                }
                response(request, 200, body)
            }
        }.build()
        withTarget { target ->
            RootImage.download("Linux", sources("valid", "corrupt", "short"), hash, target, client) { value, stage ->
                if (value == 100) assertArrayEquals(contents, target.readBytes())
                progress.add(value to stage)
            }
            assertEquals(listOf("short.example", "corrupt.example", "valid.example"), attempts)
            assertTrue(progress.any { (value, stage) -> value < 0 && "已换源" in stage && "valid.example" in stage })
            assertEquals(1, progress.count { it.first == 100 })
            assertEquals(listOf(target.name), target.parentFile!!.list()!!.toList())
        }
    }

    @Test fun totalFailureReportsHostsAndRemovesPartialImage() = runBlocking {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            if (request.url.host == "offline.example") throw IOException("连接失败")
            if (request.header("Range") != null) response(request, 206, header.toResponseBody())
            else response(request, 503, "".toResponseBody())
        }.build()
        withTarget { target ->
            val error = assertThrows(IOException::class.java) {
                runBlocking {
                    RootImage.download("Linux", sources("unavailable", "offline"), hash, target, client) { _, _ -> }
                }
            }
            assertTrue(error.message!!.contains("unavailable.example · HTTP 503"))
            assertTrue(error.message!!.contains("offline.example · 连接失败"))
            assertFalse(target.exists())
            assertTrue(target.parentFile!!.list()!!.isEmpty())
        }
    }

    @Test fun verifiedCacheSkipsNetworkAndDamagedCacheDownloadsAgain() = runBlocking {
        withTarget { target ->
            target.writeBytes(contents)
            val offline = OkHttpClient.Builder().addInterceptor { error("cache should skip network") }.build()
            RootImage.download("Linux", sources("cache"), hash, target, offline) { _, _ -> }
            target.writeText("corrupt")
            val online = OkHttpClient.Builder().addInterceptor { chain ->
                response(chain.request(), 200, contents.toResponseBody())
            }.build()
            RootImage.download("Linux", sources("cache"), hash, target, online) { _, _ -> }
            assertArrayEquals(contents, target.readBytes())
        }
    }

    @Test fun truncatedResponseResumesWithStrongValidator() = runBlocking {
        val tag = "\"stable\""
        val attempts = mutableListOf<String?>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            when (val range = request.header("Range")) {
                "bytes=0-5" -> response(request, 206, header.toResponseBody())
                null -> {
                    attempts.add(null)
                    val body = object : ResponseBody() {
                        private val prefix = header.toResponseBody()
                        override fun contentLength() = contents.size.toLong()
                        override fun contentType() = null
                        override fun source() = prefix.source()
                    }
                    response(request, 200, body).newBuilder().header("ETag", tag).build()
                }
                else -> {
                    attempts.add(range)
                    assertEquals(tag, request.header("If-Range"))
                    response(request, 206, contents.copyOfRange(6, 10).toResponseBody()).newBuilder()
                        .header("Content-Range", "bytes 6-9/10").header("ETag", tag).build()
                }
            }
        }.build()
        withTarget { target ->
            RootImage.download("Linux", sources("resume"), hash, target, client) { _, _ -> }
            assertEquals(listOf(null, "bytes=6-"), attempts)
            assertArrayEquals(contents, target.readBytes())
            assertFalse(File(target.path + ".resume").exists())
        }
    }

    @Test fun rejectsChangedValidatorAndRestartsFromZero() = runBlocking {
        val source = sources("resume")
        val attempts = mutableListOf<String?>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            attempts.add(request.header("Range"))
            if (request.header("Range") == null) response(request, 200, contents.toResponseBody())
            else response(request, 206, contents.copyOfRange(6, 10).toResponseBody()).newBuilder()
                .header("Content-Range", "bytes 6-9/10").header("ETag", "\"different\"").build()
        }.build()
        withTarget { target ->
            File(target.path + ".part").writeBytes(header)
            File(target.path + ".resume").writeText("${source.single()}\n\"previous\"\n10\n")
            RootImage.download("Linux", source, hash, target, client) { _, _ -> }
            assertEquals(listOf("bytes=6-", null), attempts)
            assertArrayEquals(contents, target.readBytes())
        }
    }

    private fun sources(vararg names: String): List<HttpUrl> =
        names.map { "https://$it.example/root.tar.xz".toHttpUrl() }

    private fun response(request: Request, code: Int, body: ResponseBody) = Response.Builder()
        .request(request).protocol(Protocol.HTTP_1_1).code(code).message("test").body(body).build()

    private suspend fun withTarget(test: suspend (File) -> Unit) {
        val dir = Files.createTempDirectory("rootfs-download").toFile()
        try {
            test(File(dir, "root.tar.xz"))
        } finally {
            dir.deleteRecursively()
        }
    }
}
