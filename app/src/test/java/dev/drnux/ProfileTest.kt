package dev.drnux

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test
import org.junit.Assume.assumeTrue

class ProfileTest {
    @Test fun oldAndNewContainers() {
        val dir = Files.createTempDirectory("profiles").toFile()
        try {
            File(dir,"info").writeText("PROOT\nAlpine 1")
            assertEquals(Guest(dir,"Alpine 1",Engine.PROOT),Guest.read(dir))
            for (os in Distro.entries) for (session in Session.entries) {
                if (!os.supports(session)) continue
                val guest = Guest(dir,"配置",Engine.CHROOT,os,session)
                guest.save()
                assertEquals(guest,Guest.read(dir))
            }
            assertEquals(listOf(Distro.ALPINE),Distro.entries.filter { it.supports(Session.MOBILE) })
        } finally { Archive.remove(dir) }
    }

    @Test fun scalePreservesBothAxes() {
        for (percent in Scale.steps) {
            val (w,h) = Scale.output(1080,2400,percent)
            assertEquals(108000.0/percent,w.toDouble(),0.5)
            assertEquals(240000.0/percent,h.toDouble(),0.5)
            assertEquals(h to w,Scale.output(2400,1080,percent))
        }
        assertThrows(IllegalArgumentException::class.java) { Scale.output(100,100,0) }
    }

    @Test fun invalidDownloadCannotCreateRoot() {
        val tmp = Files.createTempDirectory("download").toFile()
        try {
            val bad = File(tmp,"bad.tar.xz").apply { writeText("corrupt") }
            val root = File(tmp,"fs")
            assertThrows(IllegalStateException::class.java) {
                RootImage.unpack(RootImage.Image(bad, "0".repeat(64)),root) {}
            }
            assertFalse(root.exists())
        } finally { Archive.remove(tmp) }
    }

    @Test fun realLxcImages() {
        val images = File("../.work/tmoe-sources")
        val distros = Distro.entries.filter { it.lxcDirectory != null }
        assumeTrue(distros.all { File(images, "${it.lxcDirectory!!.substringBefore('/')}/rootfs.tar.xz").isFile })
        for (os in distros) {
            val source = File(images, os.lxcDirectory!!.substringBefore('/'))
            val temp = Files.createTempDirectory("arm64").toFile()
            try {
                val root = File(temp, "fs")
                val hash = LxcImages.rootHash(File(source, "SHA256SUMS").readText())
                RootImage.unpack(RootImage.Image(File(source, "rootfs.tar.xz"), hash), root) {}
                assertTrue(os.label, File(root, "usr/bin/env").canExecute())
                assertTrue(os.label, File(root, "bin/sh").canExecute())
                assertTrue(os.label, File(root, "etc/os-release").isFile)
                assertFalse(os.label, Files.isSymbolicLink(File(root, "etc/resolv.conf").toPath()))
                assertFalse(os.label, File(root, "etc/resolv.conf").exists())
                assertFalse(os.label, File(root, "etc/machine-id").exists())
            } finally { Archive.remove(temp) }
        }
    }
}
