package dev.drnux

import android.content.Context
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import android.content.Context.MODE_PRIVATE
import android.system.Os
import java.io.File
import java.util.UUID
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import nu.shel.wldroid.compositor.XkbExtractor


class Containers(private val app: Context) {
    private val base = File(app.filesDir, "boxes").apply { mkdirs() }
    val xkb = File(app.filesDir, "xkb")
    fun list() = base.listFiles().orEmpty().filter { !it.name.startsWith(".") && File(it, "info").isFile }.map(Guest::read).sortedBy { it.name }

    suspend fun create(name: String, engine: Engine, os: Distro, session: Session,
               progress: (Int, String) -> Unit) {
        require(name.isNotBlank() && name.length <= 32 && name.none { it.isISOControl() })
        require(list().none { it.name == name }) { "容器名称已存在" }
        require(os.supports(session))
        base.listFiles()?.filter { it.name.startsWith(".tmp-") }?.forEach(Archive::remove)
        val mb = when (os) {
            Distro.ALPINE -> 420
            Distro.ARCH -> 1050
            Distro.UBUNTU -> 900
            Distro.FEDORA44 -> 800
            Distro.DEBIAN -> 650
        }
        check(base.usableSpace > mb * 1024L * 1024) { "请为基础系统预留至少 $mb MB 空间" }
        val id = UUID.randomUUID().toString().take(12)
        val staging = File(base, ".tmp-$id")
        check(staging.mkdir())
        val guest = Guest(staging, name, engine, os, session)
        try {
            XkbExtractor(app).extract(xkb.path)
            if (os == Distro.ALPINE) {
                app.assets.open("alpine.drx").use { input ->
                    Archive.extract(input,guest.root) { progress(it,"正在解压内置镜像") }
                }
            } else {
                val key = app.assets.open("lxc-images.asc").use { it.readBytes() }
                val image = RootImage.cached(os, File(app.cacheDir, "lxc-rootfs"), key, progress = progress)
                progress(-1,"正在核对 SHA-256")
                RootImage.unpack(image,guest.root) { progress(it,"正在解压 ${os.title}") }
            }
            // Only prepare a fresh, verified filesystem here. Retrying an installation
            // must never write through a symlink created in an interactive session.
            fun path(relative: String): File {
                val file = File(guest.root,relative)
                check(file.canonicalFile == guest.root.canonicalFile.resolve(relative))
                return file
            }
            for (dir in listOf("run/drnux","root","tmp","dev","proc","usr/local/bin")) {
                val file = path(dir)
                check(file.mkdirs() || file.isDirectory)
            }
            Os.chmod(guest.runtime.path, 448)
            path("etc/resolv.conf").writeText(resolvers())
            path("etc/machine-id").writeText(UUID.randomUUID().toString().replace("-","") + "\n")
            fun asset(file: String, target: String, executable: Boolean = false) {
                val dst = path(target)
                app.assets.open(file).use { input -> dst.outputStream().use { input.copyTo(it) } }
                if (executable) check(dst.setExecutable(true,true))
            }
            if (session == Session.MOBILE) {
                val key = "build.postmarketos.org.rsa.pub"
                asset(key,"etc/apk/keys/$key")
            }
            asset("drnux-desktop","usr/local/bin/drnux-desktop",true)
            if (!guest.offline && session != Session.SHELL) {
                check(guest.pending.createNewFile())
            }
            guest.save()
            check(staging.renameTo(File(base, id)))
        } catch (e: Throwable) {
            Archive.remove(staging)
            throw e
        }
        val ready = guest.copy(dir=File(base,id))
        if (ready.pending.exists()) install(ready,progress)
    }

    fun diagnose(g: Guest): String = GuestAccess.acquire(g, shared = true).use {
        GuestDiagnostics.report(g, File(app.applicationInfo.nativeLibraryDir), Build.SUPPORTED_ABIS.toList()) {
            command(g.copy(engine = Engine.PROOT), "desktop", "/bin/sh", "-c", "echo DRNUX_GUEST_OK")
        }
    }

    suspend fun backup(g: Guest, destination: Uri, progress: (Int, String) -> Unit) {
        val scope = currentCoroutineContext()
        GuestAccess.acquire(g, shared = false).use {
            progress(-1, "正在写入容器备份")
            val zoom = app.getSharedPreferences("scale-${g.dir.name}", MODE_PRIVATE).getInt("percent", 100)
            val out = checkNotNull(app.contentResolver.openOutputStream(destination, "wt")) { "无法写入所选文件" }
            out.use { GuestBackup.write(g, zoom.takeIf { it in Scale.steps } ?: 100, it, scope::ensureActive) }
        }
    }

    suspend fun restore(source: Uri, progress: (Int, String) -> Unit): Guest {
        val scope = currentCoroutineContext()
        val id = UUID.randomUUID().toString().take(12)
        val staging = File(base, ".tmp-$id")
        check(staging.mkdir()) { "无法创建临时恢复目录" }
        try {
            progress(-1, "正在检查并恢复容器备份")
            val root = File(staging, "fs")
            val input = checkNotNull(app.contentResolver.openInputStream(source)) { "无法读取所选文件" }
            val info = input.use { GuestBackup.read(it, root, scope::ensureActive) }
            val env = GuestDiagnostics.resolve(root.toPath(), "/usr/bin/env").toFile()
            val shell = GuestDiagnostics.resolve(root.toPath(), "/bin/sh").toFile()
            require(env.isFile && env.canExecute() && shell.isFile && shell.canExecute()) { "备份缺少可执行的基础系统" }
            require(GuestDiagnostics.architecture(env) in Build.SUPPORTED_ABIS) { "此设备不支持备份中的客体架构" }
            val names = list().mapTo(mutableSetOf()) { it.name }
            val name = if (info.name !in names) info.name else generateSequence(2) { it + 1 }.map {
                val suffix = "（恢复 $it）"
                info.name.take(32 - suffix.length) + suffix
            }.first { it !in names }
            val guest = Guest(staging, name, Engine.PROOT, info.distro, info.session)
            for (path in listOf("dev", "proc", "sys", "run", "run/drnux")) {
                check(File(root, path).mkdir()) { "无法重新创建容器运行目录" }
            }
            Os.chmod(guest.runtime.path, 448)
            XkbExtractor(app).extract(xkb.path)
            if (info.pending) check(guest.pending.createNewFile())
            guest.save()
            scope.ensureActive()
            val destination = File(base, id)
            check(staging.renameTo(destination)) { "无法保存恢复的容器" }
            app.getSharedPreferences("scale-$id", MODE_PRIVATE).edit().putInt("percent", info.zoom).apply()
            return guest.copy(dir = destination)
        } finally {
            Archive.remove(staging)
        }
    }

    fun remove(g: Guest) = GuestAccess.acquire(g, shared = false).use { Archive.remove(g.dir) }

    private fun resolvers(): String {
        val cm = app.getSystemService(ConnectivityManager::class.java)
        return cm.getLinkProperties(cm.activeNetwork)?.dnsServers.orEmpty()
            .joinToString("") { "nameserver ${it.hostAddress}\n" }
    }

    fun install(guest: Guest, progress: (Int,String) -> Unit) = GuestAccess.acquire(guest, shared = false).use {
        check(guest.pending.exists())
        val title = "安装 ${guest.session.label}"
        progress(-1,title)
        // Package scripts need a root identity, never host root. Use PRoot also
        // to provision chroot guests before their unprivileged sessions start.
        val installer = app.assets.open("drnux-install").bufferedReader().use { it.readText() }
        val process = command(guest.copy(engine=Engine.PROOT),"desktop","/bin/sh","-c",
            installer,"drnux-install",guest.distro.name,guest.session.name,resolvers().trim()).start()
        process.outputStream.close()
        val tail = StringBuilder()
        try {
            var next = 0L
            process.inputStream.bufferedReader().useLines { lines ->
                lines.forEach { line ->
                    tail.appendLine(line.takeLast(220))
                    if (tail.length > 1300) tail.delete(0,tail.length-1100)
                    val now = android.os.SystemClock.uptimeMillis()
                    if (now >= next) {
                        progress(-1,"$title\n${line.take(110)}")
                        next = now + 250
                    }
                }
            }
            val status = process.waitFor()
            check(status == 0) { "基础系统已保留，可打开终端或继续安装。退出码 $status\n$tail" }
            check(guest.pending.delete())
        } finally {
            if (process.isAlive) {
                process.destroyForcibly()
                process.waitFor(1, java.util.concurrent.TimeUnit.SECONDS)
            }
        }
    }

    fun command(g: Guest, display: String, vararg argv: String): ProcessBuilder {
        val lib = app.applicationInfo.nativeLibraryDir
        val cmd = listOf("/usr/bin/env", "-i", "PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin",
            "HOME=/root", "TERM=xterm-256color", "LANG=C.UTF-8", "SHELL=/bin/sh",
            "XDG_RUNTIME_DIR=/run/drnux", "WAYLAND_DISPLAY=$display") + argv
        val pb = when (g.engine) {
            Engine.PROOT -> {
                val shm = File(g.dir,"shm").apply { mkdirs() }
                ProcessBuilder(listOf("$lib/libproot.so","-0","-r",g.root.path,"-b","/dev",
                    "-b","$shm:/dev/shm","-b","/proc","-w","/root","--link2symlink","--kill-on-exit") + cmd).apply {
                    environment().apply {
                        clear()
                        put("PROOT_LOADER", "$lib/libproot-loader.so")
                        put("PROOT_TMP_DIR", g.dir.path)
                        put("PROOT_IGNORE_MISSING_BINDINGS","1")
                    }
                }
            }
            Engine.CHROOT -> {
                val args = listOf("$lib/libenter.so", g.root.path) + cmd
                // Only app-controlled paths and arguments are used here. Names never enter the shell.
                ProcessBuilder("su", "-c", "exec " + args.joinToString(" ") {
                    "'" + it.replace("'", "'\\''") + "'"
                })
            }
        }
        return pb.directory(g.dir).redirectErrorStream(true)
    }
}
