package dev.drnux

import android.app.Activity
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.TextUtils
import android.view.*
import android.widget.*
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.textview.MaterialTextView
import com.google.android.material.R as M

abstract class MaterialScreen : Activity() {
    protected val fill = ViewGroup.LayoutParams.MATCH_PARENT
    protected val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
    protected val ink get() = getColor(R.color.drOnSurface)
    protected val dim get() = getColor(R.color.drOnSurfaceVariant)
    protected val green get() = getColor(R.color.drPrimary)
    protected val wide get() = resources.configuration.screenWidthDp >= 720
    protected lateinit var frame: FrameLayout
    protected fun dp(n: Int) = (resources.displayMetrics.density*n + .5f).toInt()

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        WindowCompat.setDecorFitsSystemWindows(window,false)
        frame = FrameLayout(this)
        ViewCompat.setOnApplyWindowInsetsListener(frame) { view, insets ->
            val safe = insets.getInsets(WindowInsetsCompat.Type.systemBars() or
                WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime())
            view.setPadding(safe.left,safe.top,safe.right,safe.bottom)
            insets
        }
        setContentView(frame)
        applyPalette()
    }

    override fun onConfigurationChanged(config: Configuration) {
        super.onConfigurationChanged(config)
        theme.applyStyle(R.style.Theme_Drnux,true)
        applyPalette()
    }

    private fun applyPalette() {
        val light = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK != Configuration.UI_MODE_NIGHT_YES
        frame.setBackgroundColor(getColor(R.color.drSurface))
        WindowCompat.getInsetsController(window,frame).apply {
            isAppearanceLightStatusBars = light
            isAppearanceLightNavigationBars = light
        }
    }

    // Rebind only themed controls, keeping the terminal and Wayland surface attached.
    protected fun LinearLayout.panel(build: () -> View) {
        addView(object : FrameLayout(context) {
            private var night = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
            init { addView(build(),fill,wrap) }
            override fun onConfigurationChanged(newConfig: Configuration) {
                super.onConfigurationChanged(newConfig)
                val next = newConfig.uiMode and Configuration.UI_MODE_NIGHT_MASK
                if (next == night) return
                night = next
                post {
                    removeAllViews()
                    addView(build(),fill,wrap)
                }
            }
        },fill,wrap)
    }

    protected fun row() = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
    protected fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    protected fun View.pad(x: Int, y: Int = x) = setPadding(dp(x),dp(y),dp(x),dp(y))
    protected fun LinearLayout.gap(h: Int) = addView(Space(context),dp(h),dp(h))
    protected fun LinearLayout.flex(view: View, height: Int = wrap) {
        addView(view,LinearLayout.LayoutParams(0,height,1f))
    }

    protected fun label(title: String, style: Int = M.style.TextAppearance_Material3_BodyMedium,
                        tone: Int = ink) = MaterialTextView(this).apply {
        setTextAppearance(style)
        setTextColor(tone)
        text = title
    }

    protected fun heading(title: String) = label(title,M.style.TextAppearance_Material3_HeadlineMedium)
    protected fun titleLine(title: String) = label(title,M.style.TextAppearance_Material3_TitleLarge).apply {
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }

    protected fun card() = MaterialCardView(this,null,M.attr.materialCardViewFilledStyle).apply {
        radius = dp(24).toFloat()
        setCardBackgroundColor(getColor(R.color.drSurfaceContainer))
        strokeWidth = 0
    }

    protected fun action(title: String, image: Int = 0, style: Int = M.attr.materialButtonStyle,
                         click: () -> Unit) = MaterialButton(this,null,style).apply {
        text = title
        isAllCaps = false
        minWidth = 0
        minimumWidth = 0
        minHeight = dp(48)
        minimumHeight = dp(48)
        if (image != 0) {
            setIconResource(image)
            iconGravity = MaterialButton.ICON_GRAVITY_TEXT_START
        }
        pad(12,6)
        setOnClickListener { click() }
    }

    protected fun icon(title: String, image: Int, click: () -> Unit) =
        action("",image,M.attr.materialIconButtonStyle,click).apply {
            contentDescription = title
            tooltipText = title
            iconPadding = 0
            iconSize = dp(24)
            layoutParams = LinearLayout.LayoutParams(dp(48),dp(48))
        }

    protected fun badge(image: Int) = ImageView(this).apply {
        setImageResource(image)
        imageTintList = ColorStateList.valueOf(getColor(R.color.drOnPrimaryContainer))
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(getColor(R.color.drPrimaryContainer))
        }
        pad(10)
        layoutParams = LinearLayout.LayoutParams(dp(48),dp(48))
    }
}
