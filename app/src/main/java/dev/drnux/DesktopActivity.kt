package dev.drnux

import android.app.ActivityManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.RoundedCorner
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.Toast
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder

open class DesktopActivity : MaterialScreen() {
    private var display: Desktop? = null
    private var controls: View? = null
    private var expanded = false
    private var zoom = 100
    private lateinit var sizing: DesktopSizing
    private var insets: WindowInsetsCompat? = null
    private var controlInsets = Insets.NONE
    private var outputSize: Pair<Int, Int>? = null
    private var pendingOutput: Pair<Int, Int>? = null
    private val commitOutput = Runnable { fitDesktop(commit = true) }
    private val gripWidth get() = dp(22)

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val boxes = Containers(applicationContext)
        val g = boxes.list().find { it.dir.name == intent.data?.lastPathSegment }
        if (g == null) { finishAndRemoveTask(); return }
        val test = intent.data?.authority == "touch"
        zoom = getSharedPreferences("scale-${g.dir.name}",MODE_PRIVATE)
            .getInt("percent",100).takeIf { it in Scale.steps } ?: 100
        title = if (test) "${g.name} · 触控测试" else "${g.name} · Linux"
        @Suppress("DEPRECATION")
        setTaskDescription(ActivityManager.TaskDescription(title.toString(),R.drawable.mark,green))
        frame.setBackgroundColor(Color.BLACK)
        ViewCompat.setOnApplyWindowInsetsListener(frame) { _, insets ->
            this.insets = insets
            fitDesktop()
            insets
        }
        frame.addOnLayoutChangeListener { _,_,_,_,_,_,_,_,_ -> fitDesktop() }
        startDisplay(boxes,g,test)
        if (Build.VERSION.SDK_INT >= 33)
            onBackInvokedDispatcher.registerOnBackInvokedCallback(
                android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,::back)
        immersive()
        ViewCompat.requestApplyInsets(frame)
    }

    private fun startDisplay(boxes: Containers, guest: Guest, test: Boolean) {
        sizing = DesktopSizing(guest.session, zoom, test)
        outputSize = null
        pendingOutput = null
        frame.removeCallbacks(commitOutput)
        val desktop = Desktop(this,boxes,guest,test) { log ->
            if (!isFinishing && !isDestroyed) {
                display?.close()
                val dialog = MaterialAlertDialogBuilder(this).setTitle("图形会话结束").setMessage(log)
                    .setPositiveButton("关闭") { _,_ -> finishAndRemoveTask() }
                    .setOnCancelListener { finishAndRemoveTask() }
                if (!test && guest.session != Session.WESTON) {
                    dialog.setNegativeButton("临时打开 Weston") { _,_ ->
                        display = null
                        controls = null
                        frame.removeAllViews()
                        startDisplay(boxes,guest.copy(session=Session.WESTON),false)
                    }
                }
                dialog.show()
            }
        }
        display = desktop
        desktop.visibility = View.INVISIBLE
        frame.addView(desktop,FrameLayout.LayoutParams(0,0,Gravity.TOP or Gravity.LEFT))
        if (test) Toast.makeText(this,"在灰色区域用两根手指画线，返回即可退出",Toast.LENGTH_SHORT).show()
        else renderControls(false)
        fitDesktop()
    }

    private fun fitDesktop(commit: Boolean = false) {
        val desktop = display ?: return
        val insets = insets ?: return
        val width = frame.width
        val height = frame.height
        if (width <= 0 || height <= 0) return
        // Reserve space for transient system bars even in immersive mode.
        val system = insets.getInsetsIgnoringVisibility(
            WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
        val stableInsets = Insets.max(system, roundedCornerInsets(insets, width, height))
        controlInsets = Insets.max(stableInsets, insets.getInsets(WindowInsetsCompat.Type.ime()))
        controls?.setPadding(controlInsets.left, controlInsets.top, controlInsets.right, controlInsets.bottom)
        // Give the collapsed tool handle its own space, including when the screen and desktop match.
        val gutter = if (desktop.test) 0 else gripWidth
        fun bounds(i: Insets) = Viewport.inside(width, height, i.left + gutter, i.top, i.right, i.bottom)
        val stable = bounds(stableInsets)
        val available = bounds(controlInsets)
        if (stable == null || available == null) {
            frame.removeCallbacks(commitOutput)
            pendingOutput = null
            desktop.release()
            desktop.visibility = View.INVISIBLE
            return
        }
        val (output, fitted) = sizing.layout(stable, available, zoom, outputSize)
        // During rotation, insets and measured window dimensions may arrive in separate frames.
        // Keep fitting the current buffer while waiting for a consistent output size.
        val area = if (output == outputSize || (commit && pendingOutput == output)) {
            if (output != outputSize) {
                desktop.release()
                desktop.holder.setFixedSize(output.first, output.second)
                outputSize = output
            }
            frame.removeCallbacks(commitOutput)
            pendingOutput = null
            fitted
        } else {
            if (pendingOutput != output || commit) {
                pendingOutput = output
                frame.removeCallbacks(commitOutput)
                frame.postDelayed(commitOutput, 180)
            }
            available.fit(outputSize ?: return)
        }
        val params = desktop.layoutParams as FrameLayout.LayoutParams
        if (params.width != area.width || params.height != area.height ||
            params.leftMargin != area.left || params.topMargin != area.top) {
            desktop.release()
            desktop.layoutParams = FrameLayout.LayoutParams(area.width,area.height,Gravity.TOP or Gravity.LEFT).apply {
                leftMargin = area.left
                topMargin = area.top
            }
        }
        desktop.visibility = View.VISIBLE
    }

    private fun roundedCornerInsets(insets: WindowInsetsCompat, width: Int, height: Int): Insets {
        if (Build.VERSION.SDK_INT < 31) return Insets.NONE
        val window = insets.toWindowInsets() ?: return Insets.NONE
        val tl = window.getRoundedCorner(RoundedCorner.POSITION_TOP_LEFT)?.center
        val tr = window.getRoundedCorner(RoundedCorner.POSITION_TOP_RIGHT)?.center
        val bl = window.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_LEFT)?.center
        val br = window.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_RIGHT)?.center
        // Inset the short edges to keep the rectangular desktop outside the corner arcs.
        return if (width >= height) Insets.of(
            maxOf(tl?.x ?: 0, bl?.x ?: 0).coerceIn(0, width), 0,
            (width - minOf(tr?.x ?: width, br?.x ?: width)).coerceIn(0, width), 0
        ) else Insets.of(
            0, maxOf(tl?.y ?: 0, tr?.y ?: 0).coerceIn(0, height), 0,
            (height - minOf(bl?.y ?: height, br?.y ?: height)).coerceIn(0, height)
        )
    }

    private fun immersive() {
        WindowCompat.getInsetsController(window,frame).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    override fun onWindowFocusChanged(focus: Boolean) {
        super.onWindowFocusChanged(focus)
        if (focus && display != null) immersive()
    }

    override fun onConfigurationChanged(config: Configuration) {
        super.onConfigurationChanged(config)
        frame.setBackgroundColor(Color.BLACK)
        if (display?.test == false) renderControls(expanded)
    }

    private fun renderControls(open: Boolean) {
        val desktop = display ?: return
        controls?.let { frame.removeView(it) }
        expanded = open
        val overlay = FrameLayout(this)
        if (!open) {
            val grip = ImageView(this).apply {
                contentDescription = "展开桌面工具条"
                setImageResource(R.drawable.ic_chevron)
                setColorFilter(getColor(R.color.drOnPrimaryContainer))
                background = GradientDrawable().apply {
                    val r = dp(14).toFloat()
                    cornerRadii = floatArrayOf(0f,0f,r,r,r,r,0f,0f)
                    setColor(getColor(R.color.drPrimaryContainer))
                }
                alpha = .84f
                elevation = dp(3).toFloat()
                setOnClickListener { renderControls(true) }
            }
            overlay.addView(grip,FrameLayout.LayoutParams(gripWidth,dp(56),Gravity.LEFT or Gravity.CENTER_VERTICAL))
        } else {
            // Consume the dismissing tap, so it cannot click through into the guest.
            overlay.setOnClickListener { renderControls(false) }
            val bar = row().apply {
                background = GradientDrawable().apply {
                    cornerRadius = dp(24).toFloat()
                    setColor(getColor(R.color.drSurfaceContainerHigh))
                }
                elevation = dp(8).toFloat()
                isClickable = true
                pad(5,5)
                addView(icon("收起工具条",R.drawable.ic_chevron) {
                    renderControls(false)
                }.apply { rotation = 180f })
                addView(icon("键盘",R.drawable.ic_keyboard) {
                    renderControls(false)
                    desktop.requestFocus()
                    val keyboard = WindowCompat.getInsetsController(window,desktop)
                    if (ViewCompat.getRootWindowInsets(desktop)?.isVisible(WindowInsetsCompat.Type.ime()) == true)
                        keyboard.hide(WindowInsetsCompat.Type.ime())
                    else getSystemService(InputMethodManager::class.java).showSoftInput(desktop,0)
                })
                addView(icon("应用",R.drawable.ic_apps) {
                    renderControls(false)
                    MaterialAlertDialogBuilder(this@DesktopActivity).setTitle("桌面应用")
                        .setItems(arrayOf("终端","文本编辑器","多点触控测试")) { _,i ->
                            desktop.launchTool(listOf("/usr/bin/weston-terminal","/usr/bin/weston-editor",
                                "/usr/bin/weston-simple-touch")[i])
                        }.show()
                })
                addView(action("$zoom%",style=R.attr.tonalButtonStyle) {
                    renderControls(false)
                    val levels = Scale.steps.map {
                        "$it%" + (if (it == 100) "  ·  原始大小" else "") + (if (it == zoom) "  ✓" else "")
                    }
                    MaterialAlertDialogBuilder(this@DesktopActivity).setTitle("等比缩放")
                        .setSingleChoiceItems(levels.toTypedArray(),Scale.steps.indexOf(zoom)) { dialog,index ->
                            desktop.release()
                            zoom = Scale.steps[index]
                            getSharedPreferences("scale-${desktop.guest.dir.name}",MODE_PRIVATE)
                                .edit().putInt("percent",zoom).apply()
                            fitDesktop()
                            dialog.dismiss()
                            if (!sizing.liveZoom)
                                Toast.makeText(this@DesktopActivity,"缩放比例已保存，下次打开桌面时生效",Toast.LENGTH_LONG).show()
                        }.show()
                }.apply { contentDescription = "等比缩放，当前 $zoom%" })
                gap(4)
                val mode = if (desktop.mouseMode) "鼠标" else "触控"
                addView(action(mode,if (desktop.mouseMode) R.drawable.ic_mouse else R.drawable.ic_touch,
                    R.attr.tonalButtonStyle) {
                    desktop.mouseMode = !desktop.mouseMode
                    renderControls(true)
                }.apply { contentDescription = "当前为${mode}模式，点击切换" })
            }
            val scroller = android.widget.HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
                addView(bar,wrap,wrap)
            }
            overlay.addView(scroller,FrameLayout.LayoutParams(wrap,wrap,Gravity.LEFT or Gravity.CENTER_VERTICAL)
                .apply { leftMargin = dp(6) })
            // Keep the SurfaceView's transparent region stable while revealing the controls.
            bar.startAnimation(android.view.animation.TranslateAnimation(
                -dp(72).toFloat(),0f,0f,0f).apply { duration = 155 })
        }
        overlay.setPadding(controlInsets.left, controlInsets.top, controlInsets.right, controlInsets.bottom)
        controls = overlay
        frame.addView(overlay,fill,fill)
    }

    private fun back() {
        when {
            expanded -> renderControls(false)
            display?.test == true -> finishAndRemoveTask()
            else -> moveTaskToBack(true)
        }
    }

    @Deprecated("Android 10–12 back button")
    override fun onBackPressed() = back()

    override fun onDestroy() {
        if (::sizing.isInitialized) frame.removeCallbacks(commitOutput)
        display?.close()
        display = null
        super.onDestroy()
    }
}
