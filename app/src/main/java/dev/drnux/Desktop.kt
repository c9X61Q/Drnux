package dev.drnux

import android.content.Context
import android.os.SystemClock
import android.os.Handler
import android.os.Looper
import android.view.*
import android.view.inputmethod.*
import android.text.InputType
import nu.shel.wldroid.compositor.CompositorServer
import kotlin.concurrent.thread

class Desktop(context: Context, private val boxes: Containers, val guest: Guest,
              val test: Boolean, private val error: (String) -> Unit) :
    SurfaceView(context), SurfaceHolder.Callback {
    private val main = Handler(Looper.getMainLooper())
    private var server: CompositorServer? = null
    private var process: Process? = null
    private var access: java.io.Closeable? = null
    private var closed = false
    private val touch = TouchRouter { id, action, x, y, t ->
        server?.nativeSendTouchEvent(id, action, x, y, t)
    }
    private var mouseId = -1
    var mouseMode = false
        set(value) { release(); field = value }

    init {
        holder.addCallback(this)
        isFocusableInTouchMode = true
        keepScreenOn = true
    }

    override fun onCheckIsTextEditor() = !test
    override fun onCreateInputConnection(info: EditorInfo): InputConnection? {
        if (test) return null
        info.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or
            InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        info.imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_ACTION_NONE
        return object : BaseInputConnection(this, false) {
            override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
                val str = text?.toString() ?: return false
                val keys = KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD).getEvents(str.toCharArray())
                if (keys != null) keys.forEach { dispatchKeyEvent(it) }
                else server?.nativeCommitText(str)
                return true
            }
            override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
                repeat(beforeLength.coerceIn(0,128)) {
                    dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL))
                    dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DEL))
                }
                return true
            }
        }
    }

    override fun surfaceCreated(h: SurfaceHolder) {
        if (closed) return
        try {
            server?.let {
                it.nativeResumeCompositor(h.surface)
                requestFocus()
                return
            }
            check(guest.runtime.canonicalFile == guest.dir.canonicalFile.resolve("fs/run/drnux") && guest.runtime.isDirectory) {
                "容器的 Wayland 运行目录无效"
            }
            access = GuestAccess.acquire(guest, shared = true)
            val compositor = CompositorServer()
            server = compositor
            compositor.nativeStartCompositor(h.surface, guest.runtime.path, boxes.xkb.path, false)
            val display = checkNotNull(compositor.nativeGetSocketName()) { "Wayland 合成器未启动" }
            val pb = boxes.command(guest, display, "/usr/local/bin/drnux-desktop",
                if (test) "touch" else "desktop",guest.session.name,
                h.surfaceFrame.width().toString(),h.surfaceFrame.height().toString())
            val child = pb.start()
            process = child
            main.postDelayed({
                if (process === child && compositor.nativeGetClientCount() == 0) {
                    error("等待 Wayland 客户端超时。请检查设备是否为原生 ARM64，或在终端中运行 weston --version。")
                }
            }, 30000)
            thread(name="guest-output") {
                val tail = StringBuilder()
                runCatching {
                    child.inputStream.bufferedReader().useLines { lines ->
                        lines.forEach {
                            tail.appendLine(it.takeLast(1024))
                            if (tail.length > 2000) tail.delete(0, tail.length - 1800)
                        }
                    }
                }
                val status = child.waitFor()
                main.post {
                    if (process === child) error("图形进程已退出 ($status)\n$tail")
                }
            }
            requestFocus()
        } catch (e: Exception) { fail(e) }
          catch (e: LinkageError) { fail(e) }
    }

    private fun fail(e: Throwable) {
        stop()
        post { if (!closed) error(e.message ?: e.toString()) }
    }

    override fun surfaceChanged(h: SurfaceHolder, format: Int, width: Int, height: Int) {
        release()
        server?.nativeResizeOutput(width, height)
    }

    override fun surfaceDestroyed(h: SurfaceHolder) {
        release()
        server?.nativePauseCompositor()
    }
    fun launchTool(binary: String) {
        if (closed || test || process == null) return
        thread(name="guest-tool") {
            val failure = runCatching {
                GuestAccess.acquire(guest, shared = true).use {
                    val tool = boxes.command(guest,"desktop",binary).start()
                    val output = tool.inputStream.bufferedReader().useLines { lines ->
                        lines.fold("") { _, line -> line.takeLast(180) }
                    }
                    check(tool.waitFor() == 0) { output.ifBlank { "请等桌面启动完成后重试" } }
                }
            }.exceptionOrNull()
            if (failure != null) post {
                if (!closed) android.widget.Toast.makeText(context, failure.message, android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }
    fun close() { closed = true; stop() }
    private fun stop() {
        release()
        main.removeCallbacksAndMessages(null)
        val child = process
        val held = access
        access = null
        process = null
        server?.nativeStopCompositor()
        server = null
        if (child == null) held?.close() else thread {
            held.use {
                if (!child.waitFor(1500, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                    child.destroyForcibly()
                    child.waitFor()
                }
            }
        }
    }
    fun release() {
        val t = SystemClock.uptimeMillis()
        touch.cancel(t)
        if (mouseId >= 0) server?.nativeSendPointerButton(272, 1, t)
        mouseId = -1
    }
    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (!hasWindowFocus) release()
    }
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val s = server ?: return false
        val t = e.eventTime
        val i = e.actionIndex
        if (e.actionMasked == MotionEvent.ACTION_CANCEL) { release(); return true }
        if (e.actionMasked == MotionEvent.ACTION_DOWN) { release(); requestFocus() }
        val frame = holder.surfaceFrame
        fun x(j: Int) = (e.getX(j) * frame.width()/width).coerceIn(0f, (frame.width()-1).coerceAtLeast(0).toFloat())
        fun y(j: Int) = (e.getY(j) * frame.height()/height).coerceIn(0f, (frame.height()-1).coerceAtLeast(0).toFloat())
        val id = e.getPointerId(i)
        if (mouseMode) {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    mouseId = id
                    s.nativeSendPointerMotion(x(i),y(i),t)
                    s.nativeSendPointerButton(272,0,t)
                }
                MotionEvent.ACTION_MOVE -> e.findPointerIndex(mouseId).takeIf { it >= 0 }?.let {
                    s.nativeSendPointerMotion(x(it), y(it), t)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> if (id == mouseId) release()
            }
        } else when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> touch.down(id,x(i),y(i),t)
            MotionEvent.ACTION_MOVE -> for (j in 0 until e.pointerCount)
                touch.move(e.getPointerId(j),x(j),y(j),t)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> touch.up(id,x(i),y(i),t)
        }
        return true
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val s = server ?: return super.dispatchKeyEvent(event)
        if (event.keyCode in listOf(KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN))
            return super.dispatchKeyEvent(event)
        s.nativeSendKeyEvent(event.keyCode,event.action,event.eventTime)
        return true
    }
}
