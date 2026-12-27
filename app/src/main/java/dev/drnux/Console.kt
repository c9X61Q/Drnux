package dev.drnux

import android.content.Context
import android.graphics.Typeface
import android.util.Log
import android.view.*
import android.view.inputmethod.InputMethodManager
import com.termux.terminal.TerminalSession
import com.termux.terminal.TerminalSessionClient
import com.termux.view.TerminalView
import com.termux.view.TerminalViewClient

class Console(context: Context, command: ProcessBuilder, private val done: () -> Unit) :
    TerminalViewClient, TerminalSessionClient {
    val view = TerminalView(context, null)
    val session = TerminalSession(command.command().first(), command.directory()!!.path,
        command.command().toTypedArray(), command.environment().map { "${it.key}=${it.value}" }.toTypedArray(),
        4000, this)

    init {
        view.setTerminalViewClient(this)
        view.isFocusableInTouchMode = true
        view.setBackgroundColor(android.graphics.Color.BLACK)
        view.setTextSize((14 * context.resources.displayMetrics.density).toInt())
        view.setTypeface(Typeface.MONOSPACE)
        view.attachSession(session)
    }
    fun stop() { if (session.pid > 0) session.finishIfRunning() }
    override fun onSingleTapUp(e: MotionEvent) {
        view.requestFocus()
        view.context.getSystemService(InputMethodManager::class.java).showSoftInput(view, 0)
    }
    override fun onScale(scale: Float) = 1f
    override fun onTextChanged(session: TerminalSession) = view.onScreenUpdated()
    override fun onSessionFinished(session: TerminalSession) = done()
    override fun onColorsChanged(session: TerminalSession) = view.invalidate()
    override fun onTitleChanged(session: TerminalSession) {}
    override fun onCopyTextToClipboard(session: TerminalSession, text: String) {}
    override fun onPasteTextFromClipboard(session: TerminalSession) {}
    override fun onBell(session: TerminalSession) {}
    override fun onTerminalCursorStateChange(state: Boolean) {}
    override fun getTerminalCursorStyle(): Int? = null
    override fun shouldBackButtonBeMappedToEscape() = false
    override fun shouldEnforceCharBasedInput() = true
    override fun shouldUseCtrlSpaceWorkaround() = false
    override fun isTerminalViewSelected() = true
    override fun copyModeChanged(copyMode: Boolean) {}
    override fun onKeyDown(keyCode: Int, e: KeyEvent, session: TerminalSession) = false
    override fun onKeyUp(keyCode: Int, e: KeyEvent) = false
    override fun onLongPress(event: MotionEvent) = false
    override fun readControlKey() = false
    override fun readAltKey() = false
    override fun readShiftKey() = false
    override fun readFnKey() = false
    override fun onCodePoint(codePoint: Int, ctrlDown: Boolean, session: TerminalSession) = false
    override fun onEmulatorSet() {}
    override fun logError(tag: String, message: String) { Log.e(tag, message) }
    override fun logWarn(tag: String, message: String) { Log.w(tag, message) }
    override fun logInfo(tag: String, message: String) { Log.i(tag, message) }
    override fun logDebug(tag: String, message: String) { Log.d(tag, message) }
    override fun logVerbose(tag: String, message: String) { Log.v(tag, message) }
    override fun logStackTraceWithMessage(tag: String, message: String, e: Exception) { Log.e(tag,message,e) }
    override fun logStackTrace(tag: String, e: Exception) { Log.e(tag,"terminal",e) }
}
