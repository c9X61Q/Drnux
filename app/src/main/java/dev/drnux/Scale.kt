package dev.drnux

import kotlin.math.roundToInt

object Scale {
    val steps = listOf(75,100,125,150,175,200)
    fun output(width: Int, height: Int, percent: Int): Pair<Int,Int> {
        require(percent in steps)
        val factor = 100f/percent
        return (width*factor).roundToInt().coerceAtLeast(1) to
            (height*factor).roundToInt().coerceAtLeast(1)
    }
}

/** The guest output uses the stable safe area. The IME only reduces the area for display. */
internal class DesktopSizing(session: Session, private val initialZoom: Int, private val test: Boolean = false) {
    // Nested Wayland outputs in Weston and KWin can accept live configure events.
    // Keep XWayland-based sessions at their launch size to avoid protocol errors.
    val liveZoom = !test && (session == Session.WESTON || session == Session.KDE)

    data class Layout(val output: Pair<Int, Int>, val viewport: Viewport)

    fun layout(stable: Viewport, available: Viewport, zoom: Int, committed: Pair<Int, Int>? = null): Layout {
        val output = when {
            test -> 600 to 500 // weston-simple-touch uses a fixed-size client buffer.
            liveZoom -> Scale.output(stable.width, stable.height, zoom)
            else -> committed ?: Scale.output(stable.width, stable.height, initialZoom)
        }
        return Layout(output, available.fit(output))
    }
}

/** A visible rectangle in window pixels. Fit centers the entire buffer inside it. */
internal data class Viewport(val width: Int, val height: Int, val left: Int, val top: Int) {
    fun fit(buffer: Pair<Int, Int>): Viewport {
        val factor = minOf(width.toDouble() / buffer.first, height.toDouble() / buffer.second)
        val w = (buffer.first * factor).roundToInt().coerceIn(1, width)
        val h = (buffer.second * factor).roundToInt().coerceIn(1, height)
        return Viewport(w, h, left + (width - w) / 2, top + (height - h) / 2)
    }

    companion object {
        fun inside(width: Int, height: Int, left: Int, top: Int, right: Int, bottom: Int): Viewport? {
            val w = width - left - right
            val h = height - top - bottom
            return if (w > 0 && h > 0) Viewport(w, h, left, top) else null
        }
    }
}
