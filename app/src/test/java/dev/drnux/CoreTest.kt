package dev.drnux

import java.io.*
import java.nio.file.Files
import java.util.zip.GZIPOutputStream
import org.junit.Assert.*
import org.junit.Test

class CoreTest {
    @Test fun liftedFirstFingerDoesNotChangeSecondId() {
        val events = mutableListOf<String>()
        val r = TouchRouter { id, action, x, _, _ -> events.add("$id/$action/$x") }
        r.down(5,1f,3f,0)
        r.down(19,2f,4f,1)
        r.up(5,9f,4f,2)
        r.move(19,77f,2f,3)
        r.move(5,1f,3f,4)
        r.cancel(5)
        r.cancel(6)
        assertEquals(listOf("5/0/1.0","19/0/2.0","5/2/9.0","5/1/9.0","19/2/77.0","19/3/0.0"),events)
    }
    @Test fun cancelBeforeSessionSwitch() {
        val ids = mutableListOf<Int>()
        val r = TouchRouter { id,a,_,_,_ -> if (a == 3) ids += id }
        repeat(10) { r.down(it,0f,0f,0L) }
        r.cancel(1)
        assertEquals((0..9).toList(),ids)
    }
    @Test fun archiveNeverFollowsExternalLinks() {
        val temp = Files.createTempDirectory("drnux").toFile()
        try {
            val control = File(temp,"control").apply { writeText("keep") }
            val dir = File(temp,"guest").apply { mkdir() }
            Files.createSymbolicLink(File(dir,"escape").toPath(),temp.toPath())
            Archive.remove(dir)
            assertEquals("keep",control.readText())
            val bytes = ByteArrayOutputStream()
            DataOutputStream(GZIPOutputStream(bytes)).use {
                it.writeInt(0x44525831); it.writeInt(1); it.writeUTF("../control")
            }
            assertThrows(IllegalArgumentException::class.java) {
                Archive.extract(bytes.toByteArray().inputStream(),dir) {}
            }
            assertEquals("keep",control.readText())
        } finally { Archive.remove(temp) }
    }
    @Test fun offlineDeployment() {
        val temp = Files.createTempDirectory("drnux").toFile()
        try {
            val root = File(temp,"fs")
            var percent = 0
            Archive.extract(File("src/main/assets/alpine.drx").inputStream(),root) { percent = it }
            assertEquals(100,percent)
            for (path in listOf("usr/bin/weston","usr/bin/weston-simple-touch","usr/bin/weston-terminal","usr/local/bin/drnux-desktop","bin/busybox"))
                assertTrue(path,File(root,path).canExecute())
            assertTrue(Files.isSymbolicLink(File(root,"bin/sh").toPath()))
        } finally { Archive.remove(temp) }
    }
}
