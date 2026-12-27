package dev.drnux

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.os.*
import android.view.*

/** Runs against an existing, disposable PRoot test container. No system-wide input injection. */
class TouchCheck : Instrumentation() {
    private var nested = false
    override fun onCreate(arguments: Bundle?) {
        nested = arguments?.getString("mode") == "desktop"
        start()
    }

    // Weston blends the translucent client with the wallpaper. Find its rectangular fill.
    private fun findCanvas(image: Bitmap): Rect? {
        val w = image.width
        val h = image.height
        val pixels = IntArray(w*h)
        image.getPixels(pixels,0,w,0,0,w,h)
        fun canvasColor(c: Int) = Color.red(c) in 45..135 &&
            Color.green(c) in 45..150 && Color.blue(c) in 45..155 &&
            kotlin.math.abs(Color.green(c)-Color.blue(c)) < 12
        for (y in 0..h-500 step 4) {
            var run = 0
            for (x in 0 until w) {
                run = if (canvasColor(pixels[y*w+x])) run+1 else 0
                if (run != 600) continue
                val left = x-599
                var top = y
                while (top > 0 && canvasColor(pixels[(top-1)*w+left+300])) top--
                if (top+500 <= h && canvasColor(pixels[(top+499)*w+left+300]))
                    return Rect(left,top,left+600,top+500)
            }
        }
        return null
    }

    private fun capture(view: View): Bitmap {
        val origin = IntArray(2)
        runOnMainSync {
            check(view.isShown && view.hasWindowFocus()) { "Drnux is not in the foreground" }
            view.getLocationOnScreen(origin)
        }
        val screen = uiAutomation.takeScreenshot()
        val crop = Bitmap.createBitmap(screen,origin[0],origin[1],view.width,view.height)
        return crop.copy(Bitmap.Config.ARGB_8888,false)
    }


    override fun onStart() {
        val result = Bundle()
        try {
            val guest = Containers(targetContext).list().first {
                it.engine == Engine.PROOT && it.session == Session.WESTON && !it.pending.exists()
            }
            val uri = android.net.Uri.Builder().scheme("drnux")
                .authority(if (nested) "desktop" else "touch").appendPath(guest.dir.name).build()
            val activity = startActivitySync(Intent(targetContext,DesktopActivity::class.java)
                .setData(uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NEW_DOCUMENT))
            lateinit var surface: Desktop
            runOnMainSync {
                val content = activity.findViewById<ViewGroup>(android.R.id.content)
                fun find(view: View): Desktop? {
                    if (view is Desktop) return view
                    if (view is ViewGroup) for (i in 0 until view.childCount) {
                        find(view.getChildAt(i))?.let { return it }
                    }
                    return null
                }
                surface = checkNotNull(find(content))
            }
            waitForIdleSync()
            Thread.sleep(2200)
            val canvas = if (nested) {
                runOnMainSync { surface.launchTool("/usr/bin/weston-simple-touch") }
                var found: Rect? = null
                for (i in 1..10) {
                    Thread.sleep(450)
                    val screen = capture(surface)
                    val size = surface.holder.surfaceFrame
                    val buffer = Bitmap.createScaledBitmap(screen,size.width(),size.height(),false)
                    found = findCanvas(buffer)?.let { rect ->
                        fun x(n: Int) = n*screen.width/buffer.width
                        fun y(n: Int) = n*screen.height/buffer.height
                        Rect(x(rect.left),y(rect.top),x(rect.right),y(rect.bottom))
                    }
                    if (found != null) break
                }
                checkNotNull(found) { "No Weston touch canvas" }
            } else Rect(0,0,surface.width,surface.height)
            val origin = IntArray(2)
            runOnMainSync { surface.getLocationInWindow(origin) }
            result.putString("mode",if (nested) "desktop" else "direct")
            result.putString("canvas",canvas.toShortString())
            result.putString("buffer",surface.holder.surfaceFrame.toShortString())
            val start = SystemClock.uptimeMillis()
            fun event(action: Int, count: Int, step: Int, offset: Int = 0) {
                runOnMainSync {
                    val ev = MotionEvent.obtain(start,SystemClock.uptimeMillis(),action,count,
                        Array(count) { i -> MotionEvent.PointerProperties().apply {
                            id = i+offset
                            toolType = MotionEvent.TOOL_TYPE_FINGER
                        } },
                        Array(count) { i -> MotionEvent.PointerCoords().apply {
                            x = origin[0] + canvas.left + canvas.width() * (.15f + step*.022f)
                            y = origin[1] + canvas.top + canvas.height() * (if (i+offset==0) .25f + step*.006f else .75f - step*.006f)
                            pressure = 1f
                            size = .2f
                        } },0,0,1f,1f,0,0,InputDevice.SOURCE_TOUCHSCREEN,0)
                    check(activity.dispatchTouchEvent(ev))
                    ev.recycle()
                }
                Thread.sleep(22)
            }
            event(MotionEvent.ACTION_DOWN,1,0)
            event(MotionEvent.ACTION_POINTER_DOWN or (1 shl 8),2,0)
            for (step in 1..20) event(MotionEvent.ACTION_MOVE,2,step)
            event(MotionEvent.ACTION_POINTER_UP,2,20)
            for (step in 21..30) event(MotionEvent.ACTION_MOVE,1,step,1)
            event(MotionEvent.ACTION_UP,1,30,1)
            Thread.sleep(500)
            val output = capture(surface)
            val area = Bitmap.createBitmap(output,canvas.left,canvas.top,canvas.width(),canvas.height())
            val filename = if (nested) "desktop-check.png" else "touch-check.png"
            targetContext.cacheDir.resolve(filename).outputStream().use {
                output.compress(Bitmap.CompressFormat.PNG,100,it)
            }
            val pixels = Bitmap.createScaledBitmap(area,600,500,false).copy(Bitmap.Config.ARGB_8888,false)
            var top = 0
            var bottom = 0
            var continued = 0
            for (y in 0..499) for (x in 0..599) {
                val c = pixels.getPixel(x,y)
                if (Color.red(c) - Color.blue(c) < 60) continue
                if (y < 250 && Color.red(c)-Color.green(c)>60) top++
                if (y > 250 && Color.green(c)-Color.blue(c)>60) {
                    if (x > 375) continued++ else bottom++
                }
            }
            result.putString("pixels","first=$top second=$bottom continued=$continued")
            check(top > 10 && bottom > 10 && continued > 10)
            runOnMainSync { activity.finishAndRemoveTask() }
            finish(Activity.RESULT_OK,result)
        } catch (e: Throwable) {
            result.putString("error",e.stackTraceToString())
            finish(Activity.RESULT_CANCELED,result)
        }
    }
}
