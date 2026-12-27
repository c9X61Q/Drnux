package dev.drnux

import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.bouncycastle.openpgp.PGPException
import org.bouncycastle.openpgp.PGPObjectFactory
import org.bouncycastle.openpgp.PGPPublicKeyRingCollection
import org.bouncycastle.openpgp.PGPSignature
import org.bouncycastle.openpgp.PGPSignatureList
import org.bouncycastle.openpgp.PGPUtil
import org.bouncycastle.openpgp.operator.bc.BcKeyFingerprintCalculator
import org.bouncycastle.openpgp.operator.bc.BcPGPContentVerifierBuilderProvider

/** TMOE used the BFSU/TUNA mirrors of the LXC image server. */
internal class LxcImages(key: ByteArray, client: OkHttpClient) {
    private val fingerprint = "e7fb0caec8173d669066514cbaeff88c22f6e216"
    private val keyId = 0xBAEFF88C22F6E216uL.toLong()
    private val calculator = BcKeyFingerprintCalculator()
    private val publicKey = PGPUtil.getDecoderStream(key.inputStream()).use {
        PGPPublicKeyRingCollection(it, calculator).getPublicKey(keyId)
    }.also { check(it?.fingerprint?.toHexString() == fingerprint) }
    private val metadata = client.newBuilder().callTimeout(12, TimeUnit.SECONDS).build()

    internal class Snapshot(val path: String, val hash: String, private val records: List<ByteArray>) {
        val sources get() = origins.map { "$it$path$IMAGE".toHttpUrl() }

        fun save(file: File) {
            val temporary = File(file.path + ".tmp")
            try {
                DataOutputStream(temporary.outputStream().buffered()).use { output ->
                    for (record in records) { output.writeInt(record.size); output.write(record) }
                }
                if (!temporary.renameTo(file)) throw IOException("无法保存镜像目录缓存")
            } finally {
                temporary.delete()
            }
        }
    }

    fun cached(os: Distro, file: File): Snapshot? {
        if (!file.isFile) return null
        return try {
            DataInputStream(file.inputStream().buffered()).use { input ->
                val records = limits.map { limit ->
                    val size = input.readInt()
                    if (size !in 1..limit) throw IOException("镜像目录缓存无效")
                    ByteArray(size).also { input.readFully(it) }
                }
                if (input.read() != -1) throw IOException("镜像目录缓存无效")
                snapshot(os, records)
            }
        } catch (_: IOException) { null }
    }

    fun resolve(os: Distro, cached: Snapshot?): Snapshot {
        val failures = mutableListOf<String>()
        for (origin in catalogOrigins) {
            try {
                return resolveFrom(origin, os, cached)
            } catch (error: IOException) {
                failures.add(origin.toHttpUrl().host + " · " + error.message)
            }
        }
        throw IOException("无法读取并验证 LXC 镜像目录\n${failures.joinToString("\n")}")
    }

    private fun resolveFrom(origin: String, os: Distro, cached: Snapshot?): Snapshot {
        val index = fetch(origin, "/meta/1.0/index-system", limits[0])
        val signature = fetch(origin, "/meta/1.0/index-system.asc", limits[1])
        val path = findSnapshot(os, verified(index, signature))
        if (cached?.path == path) return cached
        val sums = fetch(origin, "$path$MANIFEST", limits[2])
        val detached = fetch(origin, "$path$MANIFEST.asc", limits[3])
        return Snapshot(path, rootHash(verified(sums, detached)), listOf(index, signature, sums, detached))
    }

    private fun snapshot(os: Distro, records: List<ByteArray>) = Snapshot(
        findSnapshot(os, verified(records[0], records[1])),
        rootHash(verified(records[2], records[3])), records
    )

    private fun verified(data: ByteArray, detached: ByteArray): String {
        try {
            PGPUtil.getDecoderStream(ByteArrayInputStream(detached)).use {
                val packets = PGPObjectFactory(it, calculator)
                val signatures = packets.nextObject() as? PGPSignatureList
                if (signatures == null || signatures.size() != 1 || packets.nextObject() != null) {
                    throw IOException("LXC 镜像签名格式无效")
                }
                val signature = signatures[0]
                if (signature.keyID != keyId || signature.signatureType != PGPSignature.BINARY_DOCUMENT) {
                    throw IOException("LXC 镜像签名与内置公钥不匹配")
                }
                signature.init(BcPGPContentVerifierBuilderProvider(), publicKey)
                signature.update(data)
                if (!signature.verify()) throw IOException("LXC 镜像目录或摘要验签失败")
            }
        } catch (error: PGPException) {
            throw IOException("无法验证 LXC 镜像签名", error)
        } catch (error: RuntimeException) {
            throw IOException("LXC 镜像签名格式无效", error)
        }
        return data.toString(Charsets.UTF_8)
    }

    private fun fetch(origin: String, path: String, limit: Int): ByteArray {
        val url = "$origin$path".toHttpUrl()
        try {
            metadata.newCall(Request.Builder().url(url).build()).execute().use { response ->
                if (!response.isSuccessful) throw IOException("HTTP " + response.code)
                val body = response.body ?: throw IOException("响应无内容")
                if (body.contentLength() > limit) throw IOException("响应超过大小限制")
                val source = body.source()
                if (source.request(limit.toLong() + 1)) throw IOException("响应超过大小限制")
                return source.readByteArray()
            }
        } catch (error: IOException) {
            throw IOException(path + " · " + error.message, error)
        }
    }

    companion object {
        private const val UPSTREAM = "https://images.linuxcontainers.org"
        private const val TUNA = "https://mirrors.tuna.tsinghua.edu.cn/lxc-images"
        private const val BFSU = "https://mirrors.bfsu.edu.cn/lxc-images"
        private const val MANIFEST = "SHA256SUMS"
        private const val IMAGE = "rootfs.tar.xz"
        private val limits = listOf(256 * 1024, 8 * 1024, 32 * 1024, 8 * 1024)
        private val origins = listOf(BFSU, TUNA, UPSTREAM)
        private val catalogOrigins = listOf(UPSTREAM, TUNA, BFSU)
        private val build = Regex("[0-9]{8}_[0-9]{2}:[0-9]{2}")
        private val hashLine = Regex("([0-9a-f]{64}) [ *]rootfs[.]tar[.]xz")

        internal fun findSnapshot(os: Distro, index: String): String {
            val directory = requireNotNull(os.lxcDirectory)
            val (distro, release) = directory.split('/')
            val prefix = "/images/$directory/arm64/default/"
            return index.lineSequence().mapNotNull { line ->
                val fields = line.split(';')
                if (fields.size != 6 || fields[0] != distro || fields[1] != release ||
                    fields[2] != "arm64" || fields[3] != "default" || !build.matches(fields[4]) ||
                    fields[5] != prefix + fields[4] + "/") null else fields[5]
            }.maxOrNull() ?: throw IOException("LXC 镜像目录中没有 "+os.title+" 的 ARM64 构建")
        }

        internal fun rootHash(manifest: String): String = manifest.lineSequence()
            .mapNotNull { hashLine.matchEntire(it)?.groupValues?.get(1) }.singleOrNull()
            ?: throw IOException("LXC 镜像清单缺少唯一的 rootfs SHA-256")
    }
}
