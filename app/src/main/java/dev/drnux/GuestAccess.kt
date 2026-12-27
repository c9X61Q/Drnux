package dev.drnux

import java.io.Closeable
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.file.LinkOption
import java.nio.file.StandardOpenOption

/** Exclude backup while any app-owned guest session is alive, across desktop processes. */
internal object GuestAccess {
    private data class Held(val channel: FileChannel, val shared: Boolean, var users: Int = 1)
    private val local = mutableMapOf<String, Held>()

    @Synchronized
    fun acquire(guest: Guest, shared: Boolean): Closeable {
        val key = guest.dir.canonicalPath
        val current = local[key]
        if (current != null) {
            if (!shared || !current.shared) throw busy()
            current.users++
        } else {
            val channel = FileChannel.open(guest.dir.toPath().resolve(".access"),
                StandardOpenOption.CREATE, StandardOpenOption.READ, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)
            try {
                if (channel.tryLock(0, Long.MAX_VALUE, shared) == null) throw busy()
                local[key] = Held(channel, shared)
            } catch (e: Throwable) {
                channel.close()
                throw e
            }
        }
        return object : Closeable {
            private var closed = false
            override fun close() = synchronized(GuestAccess) {
                if (!closed) {
                    closed = true
                    val held = checkNotNull(local[key])
                    if (--held.users == 0) {
                        local.remove(key)
                        held.channel.close()
                    }
                }
            }
        }
    }

    private fun busy() = IOException("容器正在使用。请结束终端、桌面和触控测试，再重试。")
}
