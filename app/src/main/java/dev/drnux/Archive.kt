package dev.drnux

import java.io.*
import java.nio.file.*
import java.nio.file.attribute.BasicFileAttributes
import java.util.zip.GZIPInputStream

/** Only unpacks the bundled image into an empty staging directory. */
object Archive {
    fun extract(input: InputStream, root: File, progress: (Int) -> Unit) {
        check(root.mkdir()) { "无法创建部署目录" }
        val links = mutableListOf<Pair<Path, Path>>()
        val buffer = ByteArray(131072)
        DataInputStream(BufferedInputStream(GZIPInputStream(input, 65536), 131072)).use { data ->
            check(data.readInt() == 0x44525831)
            val count = data.readInt()
            require(count in 1..100000)
            var previous = -1
            repeat(count) { i ->
                val name = data.readUTF()
                require(name.split('/').none { it.isEmpty() || it == ".." || it == "." })
                val file = File(root, name)
                when (val type = data.readUnsignedByte().toChar()) {
                    'D' -> check(file.mkdir())
                    'L' -> links.add(file.toPath() to Paths.get(data.readUTF()))
                    'F', 'X' -> {
                        var remaining = data.readInt()
                        require(remaining >= 0 && file.createNewFile())
                        file.outputStream().use { out ->
                            while (remaining > 0) {
                                val n = minOf(buffer.size, remaining)
                                data.readFully(buffer, 0, n)
                                out.write(buffer, 0, n)
                                remaining -= n
                            }
                        }
                        if (type == 'X') check(file.setExecutable(true, true))
                    }
                    else -> error("镜像格式不匹配")
                }
                val percent = (i+1)*100/count
                if (percent != previous) { progress(percent); previous = percent }
            }
            check(data.read() == -1)
        }
        // Absolute links point into the guest. Never follow one while writing the image.
        for ((link, target) in links) Files.createSymbolicLink(link, target)
    }

    fun remove(dir: File) {
        if (!Files.exists(dir.toPath(), LinkOption.NOFOLLOW_LINKS)) return
        Files.walkFileTree(dir.toPath(), object : SimpleFileVisitor<Path>() {
            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                Files.delete(file)
                return FileVisitResult.CONTINUE
            }
            override fun postVisitDirectory(dir: Path, exc: IOException?): FileVisitResult {
                if (exc != null) throw exc
                Files.delete(dir)
                return FileVisitResult.CONTINUE
            }
        })
    }
}
