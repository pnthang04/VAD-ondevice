package io.github.pnthang04.vad.sample

import android.app.Activity
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.view.View
import android.view.WindowInsets
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/** Colours and view builders shared by the screens. */
internal open class ViewKit(protected val activity: Activity) {
    protected val ink = activity.getColor(R.color.ink)
    protected val muted = activity.getColor(R.color.muted)
    protected val surface = activity.getColor(R.color.surface)
    protected val page = activity.getColor(R.color.page)
    protected val accent = activity.getColor(R.color.accent)
    protected val tint = activity.getColor(R.color.tint)
    protected val line = activity.getColor(R.color.line)
    protected val onAccent = activity.getColor(R.color.on_accent)

    @Suppress("DEPRECATION")
    protected fun applyInsets(root: View) {
        val light = activity.resources.configuration.uiMode and
            Configuration.UI_MODE_NIGHT_MASK != Configuration.UI_MODE_NIGHT_YES
        val window = activity.window
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
        } else {
            var flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            if (Build.VERSION.SDK_INT >= 26) flags = flags or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            if (light) {
                flags = flags or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                if (Build.VERSION.SDK_INT >= 26) flags = flags or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            }
            window.decorView.systemUiVisibility = flags
        }
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = if (Build.VERSION.SDK_INT >= 26) Color.TRANSPARENT else Color.BLACK
        root.setOnApplyWindowInsetsListener { view, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val mask = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                    android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
                window.insetsController?.setSystemBarsAppearance(if (light) mask else 0, mask)
                val safe = insets.getInsetsIgnoringVisibility(
                    WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout(),
                )
                view.setPadding(safe.left, safe.top, safe.right, safe.bottom)
            } else if (Build.VERSION.SDK_INT >= 28) {
                val cutout = insets.displayCutout
                view.setPadding(
                    maxOf(insets.systemWindowInsetLeft, cutout?.safeInsetLeft ?: 0),
                    maxOf(insets.systemWindowInsetTop, cutout?.safeInsetTop ?: 0),
                    maxOf(insets.systemWindowInsetRight, cutout?.safeInsetRight ?: 0),
                    maxOf(insets.systemWindowInsetBottom, cutout?.safeInsetBottom ?: 0),
                )
            } else {
                view.setPadding(
                    insets.systemWindowInsetLeft,
                    insets.systemWindowInsetTop,
                    insets.systemWindowInsetRight,
                    insets.systemWindowInsetBottom,
                )
            }
            insets
        }
    }

    protected fun dp(value: Int) = (activity.resources.displayMetrics.density * value + 0.5f).toInt()

    protected fun column() = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }

    protected fun card() = column().apply {
        setPadding(dp(12), dp(8), dp(12), dp(8))
        background = shape(surface, 16).apply { setStroke(dp(1), line) }
    }

    protected fun shape(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    protected fun label(size: Float, color: Int, bold: Boolean = false) = TextView(activity).apply {
        textSize = size
        setTextColor(color)
        if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    protected fun button(fill: Int, color: Int, click: () -> Unit) = Button(activity).apply {
        isAllCaps = false
        textSize = if (fill == accent) 16f else 13f
        minWidth = 0
        minimumWidth = 0
        minHeight = dp(48)
        minimumHeight = dp(48)
        setPadding(dp(10), dp(6), dp(10), dp(6))
        setTextColor(color)
        backgroundTintList = null
        background = RippleDrawable(ColorStateList.valueOf(color and 0x00ffffff or 0x22000000),
            shape(fill, 15), null)
        setOnClickListener { click() }
    }

    protected fun LinearLayout.addBlock(view: View, gap: Int = 0, height: Int = -2) {
        addView(view, LinearLayout.LayoutParams(-1, height).apply { topMargin = dp(gap) })
    }
}
