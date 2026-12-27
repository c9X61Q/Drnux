package dev.drnux

import java.io.File

enum class Distro(val label: String, val version: String, internal val lxcDirectory: String? = null) {
    ALPINE("Alpine", "3.22.8"),
    UBUNTU("Ubuntu", "24.04 LTS", "ubuntu/noble"),
    DEBIAN("Debian", "13", "debian/trixie"),
    ARCH("Arch Linux ARM", "滚动版", "archlinux/current"),
    FEDORA44("Fedora", "44", "fedora/44");

    val title get() = "$label $version"
    fun supports(session: Session) = session != Session.MOBILE || this == ALPINE
}

enum class Session(val label: String) {
    WESTON("Weston"), XFCE("Xfce"), KDE("KDE Plasma"), GNOME("GNOME"),
    MOBILE("GNOME Mobile"), SHELL("仅终端")
}

enum class Engine(val label: String) { PROOT("PRoot"), CHROOT("chroot") }

data class Guest(val dir: File, val name: String, val engine: Engine,
                 val distro: Distro = Distro.ALPINE, val session: Session = Session.WESTON) {
    val root = File(dir, "fs")
    val runtime = File(root, "run/drnux")
    val pending = File(dir, "pending")
    val offline get() = distro == Distro.ALPINE && session in listOf(Session.WESTON, Session.SHELL)
    fun save() = File(dir,"info").writeText("${engine.name}\n$name\n${distro.name}\n${session.name}\n")
    companion object {
        fun read(dir: File): Guest {
            val lines = File(dir,"info").readLines()
            return Guest(dir, lines[1], Engine.valueOf(lines[0]),
                lines.getOrNull(2)?.let(Distro::valueOf) ?: Distro.ALPINE,
                lines.getOrNull(3)?.let(Session::valueOf) ?: Session.WESTON)
        }
    }
}
