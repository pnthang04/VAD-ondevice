package io.github.pnthang04.vad.sample

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.Locale

internal class VadScreen(
    private val activity: Activity,
    private val replay: Boolean,
    initialSensitivity: Sensitivity,
    onToggle: () -> Unit,
    onSensitivity: () -> Unit,
) {
    private val ink = activity.getColor(R.color.ink)
    private val muted = activity.getColor(R.color.muted)
    private val surface = activity.getColor(R.color.surface)
    private val page = activity.getColor(R.color.page)
    private val accent = activity.getColor(R.color.accent)
    private val startColor = activity.getColor(R.color.threshold_start)
    private val endColor = activity.getColor(R.color.threshold_end)
    private val tint = activity.getColor(R.color.tint)
    private val line = activity.getColor(R.color.line)
    private val onAccent = activity.getColor(R.color.on_accent)
    private val locale = Locale.forLanguageTag("vi-VN")

    val root = column().apply { setBackgroundColor(page) }
    private val meter = ProbabilityMeter()
    private val graph = ProbabilityGraph().apply { id = R.id.probability_graph }
    private val scroll = ScrollView(activity).apply { id = R.id.segment_history }
    private val state = label(28f, ink, bold = true).apply {
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }
    private val probability = label(14f, muted)
    private val latency = label(13f, muted)
    private val thresholdStart = label(12f, startColor, bold = true)
    private val thresholdEnd = label(12f, endColor, bold = true)
    private val total = label(22f, ink, bold = true)
    private val rows = column()
    private val historyColumns = segmentRow(
        activity.getString(R.string.segment_start), activity.getString(R.string.segment_duration), muted,
    )
    private val notice = label(13f, muted).apply {
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        setText(R.string.ready)
    }
    private val scrollHint = label(12f, muted).apply {
        setText(R.string.scroll_more)
        visibility = View.INVISIBLE
    }
    private val toggle = button(accent, onAccent, onToggle)
    private val sensitivityButton = button(tint, ink, onSensitivity)
    private var previousSegments: List<SpeechSegment>? = null
    private var selectedSensitivity = initialSensitivity
    private var statusFailed = false

    init {
        applyInsets()
        val header = column().apply {
            setPadding(dp(16), dp(4), dp(16), dp(4))
            addView(label(20f, ink, bold = true).apply { setText(R.string.app_name) })
            if (replay) {
                addBlock(label(12f, activity.getColor(R.color.replay_ink), bold = true).apply {
                    setText(R.string.replay_notice)
                    setPadding(dp(8), dp(3), dp(8), dp(3))
                    background = shape(activity.getColor(R.color.replay_background), 10)
                }, gap = 3)
            }
        }
        root.addView(header)
        val dashboard = column().apply {
            addBlock(card().apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(meter, LinearLayout.LayoutParams(dp(72), dp(72)))
                addView(column().apply {
                    addView(state)
                    addBlock(probability, gap = 2)
                    addBlock(latency, gap = 2)
                }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(12) })
            })
            addBlock(card().apply {
                addView(label(15f, ink, bold = true).apply { setText(R.string.probability_history) })
                addBlock(graph, gap = 5, height = dp(112))
                addView(LinearLayout(activity).apply {
                    setPadding(dp(34), 0, 0, 0)
                    addView(label(12f, muted).apply { setText(R.string.history_start) },
                        LinearLayout.LayoutParams(0, -2, 1f))
                    addView(label(12f, muted).apply { setText(R.string.history_end) })
                })
                addBlock(LinearLayout(activity).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(thresholdStart, LinearLayout.LayoutParams(0, -2, 1f))
                    addView(thresholdEnd, LinearLayout.LayoutParams(0, -2, 1f))
                }, gap = 4)
            }, gap = 8)
        }
        val historyHeader = column().apply {
            addView(LinearLayout(activity).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(label(14f, muted).apply { setText(R.string.total_speech) },
                    LinearLayout.LayoutParams(0, -2, 1f))
                addView(total, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) })
            })
            addBlock(label(15f, ink, bold = true).apply { setText(R.string.recent_segments) }, gap = 4)
            addBlock(historyColumns, gap = 2)
        }
        scroll.apply {
            isVerticalScrollBarEnabled = true
            scrollBarStyle = View.SCROLLBARS_INSIDE_OVERLAY
            addView(rows, FrameLayout.LayoutParams(-1, -2))
        }
        val history = card().apply {
            addBlock(historyHeader)
            addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(4) })
        }
        root.addView(DashboardBody(dashboard, history, historyHeader), LinearLayout.LayoutParams(-1, 0, 1f))
        scroll.setOnScrollChangeListener { _, _, _, _, _ -> updateScrollHint() }
        rows.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updateScrollHint() }
        scroll.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updateScrollHint() }
        root.addView(column().apply {
            setPadding(dp(12), dp(4), dp(12), dp(8))
            addView(LinearLayout(activity).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(notice, LinearLayout.LayoutParams(0, -2, 1f))
                addView(scrollHint, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(6) })
            })
            addBlock(LinearLayout(activity).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(sensitivityButton, LinearLayout.LayoutParams(0, -2, 1.2f))
                addView(toggle, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(8) })
            }, gap = 5)
        })
        selectSensitivity(initialSensitivity)
        show(SessionStats(initialSensitivity).snapshot(), initialSensitivity)
        setAction(active = false)
    }

    fun selectSensitivity(sensitivity: Sensitivity) {
        val mode = if (sensitivity == Sensitivity.DEFAULT) R.string.default_mode else R.string.sensitive_mode
        sensitivityButton.text = activity.getString(R.string.sensitivity_choice, activity.getString(mode))
        if (selectedSensitivity != sensitivity) {
            selectedSensitivity = sensitivity
            show(SessionStats(sensitivity).snapshot(), sensitivity)
            scroll.scrollTo(0, 0)
            status(R.string.sensitivity_changed)
        } else {
            showThreshold(sensitivity)
        }
    }

    fun begin(sensitivity: Sensitivity) {
        show(SessionStats(sensitivity).snapshot(), sensitivity)
        scroll.scrollTo(0, 0)
        status(R.string.starting)
        setAction(active = true)
    }

    fun stopping() {
        status(R.string.stopping)
        toggle.isEnabled = false
        toggle.alpha = 0.64f
    }

    fun finish(snapshot: SessionSnapshot, sensitivity: Sensitivity, message: Int) {
        show(snapshot, sensitivity)
        status(message)
        setAction(active = false)
    }

    fun status(message: Int) {
        notice.setText(message)
        val micError = message == R.string.error_mic_silenced || message == R.string.error_mic_unverified ||
            message == R.string.error_mic || message == R.string.mic_permission_needed ||
            message == R.string.mic_closing
        val failed = micError || message == R.string.error_model || message == R.string.error_stream ||
            message == R.string.error_replay
        val warning = activity.getColor(R.color.replay_ink)
        statusFailed = failed
        updateScrollHint()
        notice.setTextColor(if (failed) warning else muted)
        if (failed) {
            state.setText(if (micError) R.string.mic_unavailable else R.string.session_failed)
            state.setTextColor(warning)
            probability.text = activity.getString(R.string.probability, activity.getString(R.string.dash))
            meter.update(0f, false)
        }
    }

    private fun updateScrollHint() {
        scrollHint.visibility = when {
            statusFailed -> View.GONE
            scroll.canScrollVertically(1) -> View.VISIBLE
            else -> View.INVISIBLE
        }
    }

    fun show(snapshot: SessionSnapshot, sensitivity: Sensitivity) {
        val p = snapshot.probabilities.lastOrNull()
        val stateText = activity.getString(if (snapshot.speaking) R.string.speaking else R.string.silent)
        if (state.text != stateText) state.text = stateText
        val stateColor = if (snapshot.speaking) accent else ink
        if (state.currentTextColor != stateColor) state.setTextColor(stateColor)
        meter.update(p ?: 0f, snapshot.speaking)
        val probabilityText = activity.getString(
            R.string.probability, p?.let { format("%.0f %%", it * 100) } ?: activity.getString(R.string.dash),
        )
        if (probability.text != probabilityText) probability.text = probabilityText
        val latencyText = activity.getString(
            R.string.frame_time,
            p?.let { format("%.2f ms", snapshot.processingNanos / 1_000_000.0) } ?: activity.getString(R.string.dash),
        )
        if (latency.text != latencyText) latency.text = latencyText
        val totalText = seconds(snapshot.totalSpeech)
        if (total.text != totalText) total.text = totalText
        graph.snapshot = snapshot
        showThreshold(sensitivity)
        if (p != null && notice.text == activity.getString(R.string.starting)) {
            status(if (replay) R.string.replaying else R.string.listening)
        }
        if (previousSegments != snapshot.segments) {
            previousSegments = snapshot.segments
            renderSegments(snapshot.segments)
        }
    }

    private fun showThreshold(sensitivity: Sensitivity) {
        val start = activity.getString(R.string.threshold_start, format("%.0f %%", sensitivity.start * 100))
        val end = activity.getString(R.string.threshold_end, format("%.0f %%", sensitivity.end * 100))
        if (thresholdStart.text != start) thresholdStart.text = start
        if (thresholdEnd.text != end) thresholdEnd.text = end
        graph.sensitivity = sensitivity
        graph.invalidate()
    }

    private fun segmentRow(start: CharSequence, duration: CharSequence, color: Int) =
        LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(3), dp(4), dp(3))
            addView(label(14f, color).apply { text = start }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(label(14f, color).apply {
                text = duration
                gravity = Gravity.END
            }, LinearLayout.LayoutParams(0, -2, 1f))
        }

    private fun renderSegments(segments: List<SpeechSegment>) {
        rows.removeAllViews()
        if (segments.isEmpty()) {
            rows.addView(label(14f, muted).apply { setText(R.string.no_segments) })
            return
        }
        segments.forEach { segment ->
            rows.addView(column().apply {
                addView(View(activity).apply { setBackgroundColor(line) }, LinearLayout.LayoutParams(-1, dp(1)))
                addView(segmentRow(seconds(segment.start), seconds(segment.duration), ink))
            })
        }
    }

    private fun setAction(active: Boolean) {
        toggle.isEnabled = true
        toggle.alpha = 1f
        toggle.setText(when {
            active -> R.string.stop
            replay -> R.string.play_replay
            else -> R.string.start
        })
        sensitivityButton.isEnabled = !active
        sensitivityButton.alpha = if (active) 0.64f else 1f
    }

    @Suppress("DEPRECATION")
    private fun applyInsets() {
        val light = activity.resources.configuration.uiMode and
            android.content.res.Configuration.UI_MODE_NIGHT_MASK != android.content.res.Configuration.UI_MODE_NIGHT_YES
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

    private fun seconds(samples: Long) =
        activity.getString(R.string.seconds, format("%.2f", samples.toDouble() / SAMPLE_RATE))
    private fun format(pattern: String, value: Number) = String.format(locale, pattern, value)
    private fun dp(value: Int) = (activity.resources.displayMetrics.density * value + 0.5f).toInt()
    private fun column() = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
    private fun card() = column().apply {
        setPadding(dp(12), dp(8), dp(12), dp(8))
        background = shape(surface, 16).apply { setStroke(dp(1), line) }
    }
    private fun shape(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }
    private fun label(size: Float, color: Int, bold: Boolean = false) = TextView(activity).apply {
        textSize = size
        setTextColor(color)
        if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private fun button(fill: Int, color: Int, click: () -> Unit) = Button(activity).apply {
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
    private fun LinearLayout.addBlock(view: View, gap: Int = 0, height: Int = -2) {
        addView(view, LinearLayout.LayoutParams(-1, height).apply { topMargin = dp(gap) })
    }

    // The dashboard and history get independent viewports. A wide, short window
    // places them side by side; a very short dashboard can scroll independently.
    private inner class DashboardBody(
        private val dashboard: LinearLayout,
        private val history: LinearLayout,
        private val historyHeader: LinearLayout,
    ) : ViewGroup(activity) {
        private val dashboardScroll = ScrollView(activity).apply {
            isVerticalScrollBarEnabled = true
            addView(dashboard, FrameLayout.LayoutParams(-1, -2))
        }
        private var sideBySide = false

        init {
            addView(dashboardScroll, LayoutParams(-1, -1))
            addView(history, LayoutParams(-1, -1))
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val width = MeasureSpec.getSize(widthMeasureSpec)
            val height = MeasureSpec.getSize(heightMeasureSpec)
            val gap = dp(8)
            val available = (width - dp(24)).coerceAtLeast(0)
            sideBySide = available >= dp(520) && width > height * 1.2f
            val dashboardWidth = if (sideBySide) ((available - gap) * 0.56f).toInt() else available
            val historyWidth = if (sideBySide) available - gap - dashboardWidth else available
            val unbounded = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
            fun exact(size: Int) = MeasureSpec.makeMeasureSpec(size.coerceAtLeast(0), MeasureSpec.EXACTLY)

            // Give the live indicator more room on taller portrait screens.
            val meterSize = if (sideBySide) dp(72) else
                dp(72) + ((height - dp(420)) / 8).coerceIn(0, dp(16))
            if (meter.layoutParams.height != meterSize) {
                meter.layoutParams.width = meterSize
                meter.layoutParams.height = meterSize
                meter.forceLayout()
                (meter.parent as View).forceLayout()
                dashboard.forceLayout()
                dashboardScroll.forceLayout()
            }

            // Measure text at its actual width and font scale before allocating chart space.
            dashboard.measure(exact(dashboardWidth), unbounded)
            val fixed = dashboard.measuredHeight - graph.measuredHeight
            val historyInnerWidth = exact(historyWidth - history.paddingLeft - history.paddingRight)
            historyHeader.measure(historyInnerWidth, unbounded)
            // The column headings have the same font and padding as a segment.
            // Keeping this measurement independent of the data avoids resizing
            // the list when the first result arrives.
            val rowHeight = maxOf(dp(28), historyColumns.measuredHeight + dp(1))
            val historyChrome = historyHeader.measuredHeight + history.paddingTop +
                history.paddingBottom + dp(4)
            val historyMinimum = historyChrome + rowHeight
            val room = height - gap - fixed - historyChrome
            val chartHeight = if (sideBySide) {
                (height - fixed).coerceIn(dp(80), dp(240))
            } else {
                // Share the flexible space between the plot and the list. Keep
                // two rows when there is enough space for both and an 88 dp plot.
                val reservedRows = if (room >= dp(88) + 2 * rowHeight) 2 else 1
                val chartLimit = (room - reservedRows * rowHeight).coerceAtLeast(dp(80))
                (room / 2).coerceIn(dp(96), dp(240)).coerceAtMost(chartLimit)
            }
            if (graph.layoutParams.height != chartHeight) {
                graph.layoutParams.height = chartHeight
                graph.forceLayout()
                (graph.parent as View).forceLayout()
                dashboard.forceLayout()
                dashboardScroll.forceLayout()
            }
            val dashboardHeight = if (sideBySide) height else {
                val minimumDashboard = minOf(dp(72), height / 2)
                val maximum = (height - gap - historyMinimum).coerceAtLeast(minimumDashboard)
                (fixed + chartHeight).coerceAtMost(maximum).coerceAtMost(height)
            }
            val historyHeight = if (sideBySide) height else (height - dashboardHeight - gap).coerceAtLeast(0)
            dashboardScroll.measure(exact(dashboardWidth), exact(dashboardHeight))
            history.measure(exact(historyWidth), exact(historyHeight))
            setMeasuredDimension(width, height)
        }

        override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
            val x = dp(12)
            dashboardScroll.layout(x, 0, x + dashboardScroll.measuredWidth, dashboardScroll.measuredHeight)
            val historyLeft = if (sideBySide) x + dashboardScroll.measuredWidth + dp(8) else x
            val historyTop = if (sideBySide) 0 else dashboardScroll.measuredHeight + dp(8)
            history.layout(historyLeft, historyTop, historyLeft + history.measuredWidth,
                historyTop + history.measuredHeight)
        }
    }

    private inner class ProbabilityMeter : View(activity) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private var probability = 0f
        private var speaking = false

        fun update(probability: Float, speaking: Boolean) {
            this.probability = probability
            this.speaking = speaking
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            val x = width / 2f
            val y = height / 2f
            val radius = minOf(x, y) - dp(5)
            paint.style = Paint.Style.FILL
            paint.color = tint
            canvas.drawCircle(x, y, radius * (0.54f + 0.37f * probability), paint)
            paint.color = if (speaking) accent else muted
            canvas.drawCircle(x, y, radius * (0.26f + 0.22f * probability), paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = dp(3).toFloat()
            paint.color = line
            canvas.drawCircle(x, y, radius, paint)
            paint.color = accent
            paint.strokeCap = Paint.Cap.ROUND
            canvas.drawArc(x - radius, y - radius, x + radius, y + radius, -90f,
                360f * probability, false, paint)
        }
    }

    private inner class ProbabilityGraph : View(activity) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val path = Path()
        private val dash = DashPathEffect(floatArrayOf(dp(5).toFloat(), dp(4).toFloat()), 0f)
        private val ticks = floatArrayOf(1f, 0.5f, 0f)
        private val tickLabels = ticks.map { format("%.0f%%", it * 100) }
        var sensitivity = Sensitivity.DEFAULT
        var snapshot: SessionSnapshot? = null

        override fun onDraw(canvas: Canvas) {
            paint.style = Paint.Style.FILL
            paint.textSize = 12f * resources.displayMetrics.scaledDensity
            paint.textAlign = Paint.Align.RIGHT
            val metrics = paint.fontMetrics
            val plotLeft = maxOf(dp(34).toFloat(), tickLabels.maxOf { paint.measureText(it) } + dp(6))
            val plotRight = width - dp(3).toFloat()
            val halfLabel = (metrics.descent - metrics.ascent) / 2
            val plotTop = halfLabel + dp(2)
            val plotBottom = height - halfLabel - dp(2)
            val h = plotBottom - plotTop
            val w = plotRight - plotLeft
            if (h <= 0f || w <= 0f) return

            ticks.forEachIndexed { index, value ->
                val y = plotTop + (1f - value) * h
                paint.color = muted
                canvas.drawText(tickLabels[index], plotLeft - dp(5), y - (metrics.ascent + metrics.descent) / 2, paint)
                paint.color = line
                paint.strokeWidth = dp(1).toFloat()
                canvas.drawLine(plotLeft, y, plotRight, y, paint)
            }
            for (i in 0..4) {
                val x = plotLeft + w * i / 4
                canvas.drawLine(x, plotTop, x, plotBottom, paint)
            }
            paint.strokeWidth = dp(2).toFloat()
            paint.color = startColor
            val startY = plotTop + (1f - sensitivity.start) * h
            canvas.drawLine(plotLeft, startY, plotRight, startY, paint)
            paint.color = endColor
            paint.pathEffect = dash
            val endY = plotTop + (1f - sensitivity.end) * h
            canvas.drawLine(plotLeft, endY, plotRight, endY, paint)
            paint.pathEffect = null

            val data = snapshot ?: return
            val window = (HISTORY_SECONDS * SAMPLE_RATE).toFloat()
            path.rewind()
            val save = canvas.save()
            canvas.clipRect(plotLeft, plotTop - dp(2), plotRight + dp(2), plotBottom + dp(2))
            data.probabilities.forEachIndexed { i, probability ->
                val x = plotLeft + w * (1f - (data.elapsed - data.timestamps[i]) / window)
                val y = plotTop + h * (1f - probability)
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                if (data.probabilities.size == 1) {
                    paint.color = accent
                    canvas.drawCircle(x, y, dp(2).toFloat(), paint)
                }
            }
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = dp(3).toFloat()
            paint.strokeJoin = Paint.Join.ROUND
            paint.color = accent
            canvas.drawPath(path, paint)
            paint.style = Paint.Style.FILL
            canvas.restoreToCount(save)
        }
    }
}
