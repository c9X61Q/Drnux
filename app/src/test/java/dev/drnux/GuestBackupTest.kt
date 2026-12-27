package dev.drnux

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Paths
import java.util.zip.GZIPOutputStream
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.archivers.tar.TarConstants
import org.junit.Assert.*
import org.junit.Test

class GuestBackupTest {
    @Test fun roundTripPreservesConfigurationLinksAndExecutableFiles() = inTemp { dir ->
        val guest = Guest(dir, "Debian 测试", Engine.CHROOT, Distro.DEBIAN, Session.XFCE)
        val home = File(guest.root, "root").apply { mkdirs() }
        File(home, "工具").apply { writeText("hello"); assertTrue(setExecutable(true, true)) }
        File(guest.root, "run").apply { mkdirs(); resolve("socket-cache").writeText("ignored") }
        Files.createSymbolicLink(File(home, "shortcut").toPath(), Paths.get("/root/工具"))
        guest.pending.createNewFile()
        val bytes = ByteArrayOutputStream().also { GuestBackup.write(guest, 150, it) {} }.toByteArray()
        val restored = File(dir, "restore")
        val info = GuestBackup.read(bytes.inputStream(), restored) {}
        assertEquals(GuestBackup.Info(guest.name, guest.distro, guest.session, true, 150), info)
        assertEquals("hello", File(restored, "root/工具").readText())
        assertTrue(File(restored, "root/工具").canExecute())
        assertEquals("/root/工具", Files.readSymbolicLink(File(restored, "root/shortcut").toPath()).toString())
        assertFalse(File(restored, "run").exists())
        assertThrows(IOException::class.java) {
            GuestBackup.read(ByteArrayInputStream(bytes.copyOf(bytes.size - 6)), File(dir, "broken")) {}
        }
    }

    @Test fun restoreRejectsTraversalAndLinkParents() = inTemp { dir ->
        val traversal = bundle { entry(it, "fs/../outside", "escaped") }
        assertThrows(IllegalArgumentException::class.java) { GuestBackup.read(traversal.inputStream(), File(dir, "a")) {} }
        val link = bundle { tar ->
            tar.putArchiveEntry(TarArchiveEntry("fs/jump", TarConstants.LF_SYMLINK).apply { linkName = dir.path })
            tar.closeArchiveEntry()
            entry(tar, "fs/jump/outside", "escaped")
        }
        assertThrows(IllegalArgumentException::class.java) { GuestBackup.read(link.inputStream(), File(dir, "b")) {} }
        assertFalse(File(dir, "outside").exists())
    }

    @Test fun restoreRejectsMissingCompletionMarkerAndDuplicateNames() = inTemp { dir ->
        val incomplete = bundle(end = false) { entry(it, "fs/file", "content") }
        assertThrows(IllegalStateException::class.java) { GuestBackup.read(incomplete.inputStream(), File(dir, "incomplete")) {} }
        val duplicate = bundle { entry(it, "fs/file", "a"); entry(it, "fs/file", "b") }
        assertThrows(IllegalArgumentException::class.java) { GuestBackup.read(duplicate.inputStream(), File(dir, "duplicate")) {} }
    }

    @Test fun exportLockRejectsActiveSessionsUntilAllHaveExited() = inTemp { dir ->
        val guest = Guest(dir, "QA", Engine.PROOT)
        GuestAccess.acquire(guest, shared = true).use {
            GuestAccess.acquire(guest, shared = true).use {
                assertThrows(IOException::class.java) { GuestAccess.acquire(guest, shared = false) }
            }
            assertThrows(IOException::class.java) { GuestAccess.acquire(guest, shared = false) }
        }
        GuestAccess.acquire(guest, shared = false).use {
            assertThrows(IOException::class.java) { GuestAccess.acquire(guest, shared = true) }
        }
        GuestAccess.acquire(guest, shared = true).close()
    }

    @Test fun diagnosticResolvesAbsoluteGuestLinksAndReadsElfArchitecture() = inTemp { dir ->
        val usr = dir.resolve("usr/bin").apply { mkdirs() }
        val binary = usr.resolve("env").apply {
            writeBytes(ByteArray(20).also {
                byteArrayOf(0x7f, 0x45, 0x4c, 0x46).copyInto(it)
                it[5] = 1
                it[18] = 183.toByte()
            })
        }
        Files.createSymbolicLink(dir.resolve("bin").toPath(), Paths.get("/usr/bin"))
        assertEquals(binary, GuestDiagnostics.resolve(dir.toPath(), "/bin/env").toFile())
        assertEquals("arm64-v8a", GuestDiagnostics.architecture(binary))
        Files.createSymbolicLink(usr.resolve("loop").toPath(), Paths.get("/bin/loop"))
        assertThrows(IllegalArgumentException::class.java) { GuestDiagnostics.resolve(dir.toPath(), "/bin/loop") }
    }

    private fun entry(tar: TarArchiveOutputStream, name: String, value: String) {
        val body = value.toByteArray()
        tar.putArchiveEntry(TarArchiveEntry(name).apply { size = body.size.toLong() })
        tar.write(body)
        tar.closeArchiveEntry()
    }

    private fun bundle(end: Boolean = true, add: (TarArchiveOutputStream) -> Unit): ByteArray {
        val out = ByteArrayOutputStream()
        TarArchiveOutputStream(GZIPOutputStream(out)).use {
            entry(it, "drnux-backup", "1\nDemo\nALPINE\nSHELL\nfalse\n100\n")
            add(it)
            if (end) entry(it, "drnux-backup-complete", "")
        }
        return out.toByteArray()
    }

    private fun inTemp(action: (File) -> Unit) {
        val dir = Files.createTempDirectory("guest-backup-").toFile()
        try { action(dir) } finally { Archive.remove(dir) }
    }
}
