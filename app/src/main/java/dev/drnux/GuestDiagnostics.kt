package dev.drnux

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

internal object GuestDiagnostics {
    /** Resolve guest links with absolute targets rooted in the guest filesystem. */
    internal fun resolve(root: Path, path: String): Path {
        val unresolved = ArrayDeque(path.split('/'))
        var resolved = root
        var links = 0
        while (unresolved.isNotEmpty()) {
            val part = unresolved.removeFirst()
            if (part.isEmpty() || part == ".") continue
            if (part == "..") {
                if (resolved != root) resolved = resolved.parent
                continue
            }
            val candidate = resolved.resolve(part)
            if (Files.isSymbolicLink(candidate)) {
                require(++links <= 40) { "客体符号链接循环" }
                val target = Files.readSymbolicLink(candidate)
                if (target.isAbsolute) resolved = root
                target.toString().split('/').asReversed().forEach(unresolved::addFirst)
            } else resolved = candidate
        }
        return resolved
    }

    internal fun architecture(binary: File): String {
        val elf = ByteArray(20).also { bytes -> DataInputStream(binary.inputStream()).use { it.readFully(bytes) } }
        require(elf.copyOf(4).contentEquals(byteArrayOf(0x7f, 0x45, 0x4c, 0x46)) && elf[5].toInt() in 1..2) { "客体 /usr/bin/env 不是 ELF 文件" }
        val low = if (elf[5] == 2.toByte()) 19 else 18
        val number = (elf[low].toInt() and 255) or ((elf[37 - low].toInt() and 255) shl 8)
        return when (number) {
            183 -> "arm64-v8a"
            62 -> "x86_64"
            40 -> "armeabi-v7a"
            3 -> "x86"
            else -> "ELF 架构 $number"
        }
    }

    fun report(g: Guest, lib: File, supported: List<String>, command: () -> ProcessBuilder): String = buildString {
        val root = g.root.toPath()
        appendLine("设备 ABI    " + supported.joinToString())
        appendLine("运行方式    " + g.engine.label)
        appendLine("PRoot 程序    " + present(File(lib, "libproot.so").canExecute()))
        appendLine("PRoot 加载器    " + present(File(lib, "libproot-loader.so").canRead()))
        val guestArch = try {
            val env = resolve(root, "/usr/bin/env").toFile()
            check(env.isFile && env.canExecute()) { "客体 /usr/bin/env 缺失或不可执行" }
            architecture(env)
        } catch (e: Exception) {
            appendLine(e.message ?: "无法识别客体架构")
            return@buildString
        }
        appendLine("客体 ABI    $guestArch")
        if (guestArch !in supported) {
            appendLine("设备未声明支持此客体架构")
            return@buildString
        }
        appendLine("共享内存目录    " + present(File(g.dir, "shm").isDirectory || g.dir.canWrite()))
        appendLine("Wayland 运行目录    " + present(Files.isDirectory(g.runtime.toPath()) && g.runtime.canonicalFile == g.dir.canonicalFile.resolve("fs/run/drnux")))
        appendLine("桌面配置    " + if (g.pending.exists()) "待安装" else g.session.label)
        if (g.engine == Engine.CHROOT) appendLine("以下使用 PRoot 检查客体，不调用 su。")
        appendLine()
        try {
            val process = command().start()
            process.outputStream.close()
            val tail = ByteArrayOutputStream()
            val reader = thread(isDaemon = true, name = "diagnostic-output") {
                runCatching {
                    process.inputStream.use { input ->
                        val buffer = ByteArray(4096)
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            synchronized(tail) { tail.write(buffer, 0, minOf(n, 4096 - tail.size())) }
                        }
                    }
                }
            }
            try {
                if (process.waitFor(10, TimeUnit.SECONDS)) {
                    reader.join(500)
                    val log = synchronized(tail) { tail.toString(Charsets.UTF_8.name()).trim() }
                    val started = process.exitValue() == 0 && log.lineSequence().any { it == "DRNUX_GUEST_OK" }
                    appendLine(if (started) "客体命令启动成功" else "客体命令未能启动（退出码 ${process.exitValue()}）")
                    for (line in log.lineSequence().filter { it != "DRNUX_GUEST_OK" }) appendLine(line)
                } else appendLine("客体启动检查超时（10 秒）")
            } finally {
                if (process.isAlive) {
                    process.destroyForcibly()
                    process.waitFor(1, TimeUnit.SECONDS)
                }
            }
        } catch (e: Exception) {
            appendLine("无法启动 PRoot    " + (e.message ?: e.javaClass.simpleName))
        }
    }.trimEnd()

    private fun present(ok: Boolean) = if (ok) "可用" else "缺失或不可访问"
}
