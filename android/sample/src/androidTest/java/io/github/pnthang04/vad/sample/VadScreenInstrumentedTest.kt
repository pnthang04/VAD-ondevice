package io.github.pnthang04.vad.sample

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Insets
import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import android.view.DisplayCutout
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.Button
import android.widget.ScrollView
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.pnthang04.vad.VadEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VadScreenInstrumentedTest {
    @Test
    @Suppress("DEPRECATION")
    fun windowInsetsProtectContentOnSupportedApis() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            // Older APIs have no public WindowInsets builder. Wait for a real
            // window inset dispatch before constructing a legacy test input.
            var original: WindowInsets? = null
            if (Build.VERSION.SDK_INT < 29) {
                val deadline = SystemClock.elapsedRealtime() + 5000
                do {
                    scenario.onActivity { original = it.window.decorView.rootWindowInsets }
                    if (original != null) break
                    SystemClock.sleep(20)
                } while (SystemClock.elapsedRealtime() < deadline)
            }
            scenario.onActivity { activity ->
                val screen = VadScreen(activity, false, Sensitivity.DEFAULT, {}, {})
                val expected: Rect
                val insets = if (Build.VERSION.SDK_INT >= 30) {
                    expected = Rect(11, 43, 13, 29)
                    WindowInsets.Builder()
                        .setInsetsIgnoringVisibility(WindowInsets.Type.systemBars(), Insets.of(7, 19, 13, 29))
                        .setInsetsIgnoringVisibility(WindowInsets.Type.displayCutout(), Insets.of(11, 43, 0, 0))
                        .build()
                } else if (Build.VERSION.SDK_INT >= 29) {
                    expected = Rect(11, 43, 13, 31)
                    val cutout = DisplayCutout(
                        Rect(11, 43, 9, 31),
                        listOf(Rect(0, 100, 11, 140), Rect(100, 0, 140, 43),
                            Rect(391, 100, 400, 140), Rect(100, 769, 140, 800)),
                    )
                    WindowInsets.Builder()
                        .setSystemWindowInsets(Insets.of(7, 19, 13, 29))
                        .setDisplayCutout(cutout)
                        .build()
                } else {
                    val legacyInsets = requireNotNull(original) { "No insets dispatched by the test window" }
                    val bars = Rect(7, 19, 13, 29)
                    expected = Rect(bars)
                    if (Build.VERSION.SDK_INT >= 28) {
                        val cutout = legacyInsets.displayCutout
                        if (cutout != null) {
                            expected.set(
                                maxOf(bars.left, cutout.safeInsetLeft),
                                maxOf(bars.top, cutout.safeInsetTop),
                                maxOf(bars.right, cutout.safeInsetRight),
                                maxOf(bars.bottom, cutout.safeInsetBottom),
                            )
                        }
                    }
                    legacyInsets.replaceSystemWindowInsets(bars)
                }
                screen.root.dispatchApplyWindowInsets(insets)
                assertEquals(expected, Rect(screen.root.paddingLeft, screen.root.paddingTop,
                    screen.root.paddingRight, screen.root.paddingBottom))
                // Insets can be dispatched more than once after configuration changes.
                screen.root.dispatchApplyWindowInsets(insets)
                assertEquals(expected, Rect(screen.root.paddingLeft, screen.root.paddingTop,
                    screen.root.paddingRight, screen.root.paddingBottom))
            }
        }
    }

    @Test
    fun segmentHistoryEvictsOldEntriesOnDevice() {
        val stats = SessionStats(Sensitivity.DEFAULT)
        repeat(20) { addSegment(stats) }
        stats.finish()
        val snapshot = stats.snapshot()
        assertEquals(8, snapshot.segments.size)
        assertEquals(19L * 13 * FRAME_SAMPLES, snapshot.segments.first().start)
        assertEquals(12L * 13 * FRAME_SAMPLES, snapshot.segments.last().start)
        assertEquals(20L * 3 * FRAME_SAMPLES, snapshot.totalSpeech)
    }

    @Test
    fun compactMicrophoneIdleShowsAllSummaryFields() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val screen = VadScreen(activity, false, Sensitivity.DEFAULT, {}, {})
                layoutCompact(screen.root)
                assertSummaryVisible(screen.root)
                assertVisible(screen.root, "Chưa có đoạn nói đã kết thúc")
                assertVisible(screen.root, "0,00 giây")
                assertVisible(screen.root, "Bắt đầu", button = true)
                assertVisible(screen.root, "Độ nhạy · Mặc định")
                assertControlsShareRow(screen.root)
            }
        }
    }

    @Test
    fun deviceCheckEntryKeepsTheCompactLayout() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                var opened = 0
                val plain = VadScreen(activity, false, Sensitivity.DEFAULT, {}, {})
                val screen = VadScreen(activity, false, Sensitivity.DEFAULT, {}, {}, { opened++ })
                layoutCompact(plain.root)
                layoutCompact(screen.root)
                assertSummaryVisible(screen.root)
                assertVisible(screen.root, "Kiểm tra máy")
                assertControlsShareRow(screen.root)
                assertEquals(scrollView(plain.root).height, scrollView(screen.root).height)
                descendants(screen.root).filterIsInstance<TextView>()
                    .single { it.text.toString() == "Kiểm tra máy" }.performClick()
                assertEquals(1, opened)
            }
        }
    }

    @Test
    fun compactReplayKeepsSummaryAndFirstSegmentVisibleThroughout() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val sensitivity = Sensitivity.DEFAULT
                val screen = VadScreen(activity, true, sensitivity, {}, {})
                val stats = SessionStats(sensitivity)
                screen.begin(sensitivity)
                layoutCompact(screen.root)
                assertSummaryVisible(screen.root)
                assertVisible(screen.root, "REPLAY TỪ FILE - KHÔNG PHẢI MIC")
                assertVisible(screen.root, "Đang khởi động…")
                assertVisible(screen.root, "Chưa có đoạn nói đã kết thúc")

                // Two finished segments and an ongoing one, while replay is running.
                repeat(2) { addSegment(stats) }
                repeat(2) { stats.add(0.9f, null, 1_250_000) }
                stats.add(0.9f, VadEvent.SpeechStart, 1_250_000)
                screen.show(stats.snapshot(), sensitivity)
                layoutCompact(screen.root)
                assertSummaryVisible(screen.root)
                assertVisible(screen.root, "ĐANG NÓI")
                assertVisible(screen.root, "Xử lý mỗi frame · 1,25 ms")
                assertVisible(screen.root, "Đang phát tệp")
                assertVisible(screen.root, "Dừng")
                assertVisible(screen.root, "REPLAY TỪ FILE - KHÔNG PHẢI MIC")
                assertVisible(screen.root, "0,42 giây") // latest finished segment start
                assertVisible(screen.root, "0,10 giây") // segment duration
                assertVisible(screen.root, "0,29 giây") // total speech so far
                assertControlsShareRow(screen.root)
                val activeViewport = scrollView(screen.root).height

                stats.finish()
                screen.finish(stats.snapshot(), sensitivity, R.string.replay_finished)
                layoutCompact(screen.root)
                assertSummaryVisible(screen.root)
                assertVisible(screen.root, "Đã phát xong")
                assertVisible(screen.root, "Phát lại")
                assertVisible(screen.root, "REPLAY TỪ FILE - KHÔNG PHẢI MIC")
                assertVisible(screen.root, "Xử lý mỗi frame · 1,25 ms")
                assertVisible(screen.root, "0,83 giây") // newest segment start
                assertVisible(screen.root, "0,29 giây") // full session total
                assertControlsShareRow(screen.root)
                assertEquals(activeViewport, scrollView(screen.root).height)
            }
        }
    }

    @Test
    fun overflowingHistoryAdvertisesScrollingAndKeepsControlsVisible() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val sensitivity = Sensitivity.DEFAULT
                val screen = VadScreen(activity, true, sensitivity, {}, {})
                val stats = SessionStats(sensitivity)
                repeat(8) { addSegment(stats) }
                stats.finish()
                screen.finish(stats.snapshot(), sensitivity, R.string.replay_finished)
                layoutCompact(screen.root)

                val scroll = scrollView(screen.root)
                assertTrue(scroll.canScrollVertically(1))
                assertVisible(screen.root, "Cuộn để xem thêm ↓")
                assertSummaryVisible(screen.root)

                val viewport = boundsInRoot(screen.root, scroll)
                scroll.scrollTo(0, scroll.getChildAt(0).height)
                assertTrue("History must actually scroll", scroll.scrollY > 0)
                assertEquals(viewport, boundsInRoot(screen.root, scroll))
                assertFalse(scroll.canScrollVertically(1))
                assertSummaryVisible(screen.root)
                assertVisible(screen.root, "0,00 giây")
                assertVisible(screen.root, "REPLAY TỪ FILE - KHÔNG PHẢI MIC")
                assertVisible(screen.root, "Phát lại")
                assertVisible(screen.root, "Độ nhạy · Mặc định")
                assertControlsShareRow(screen.root)
            }
        }
    }

    @Test
    fun microphonePolicyErrorReplacesLiveStateAndAllowsRetry() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val sensitivity = Sensitivity.DEFAULT
                val screen = VadScreen(activity, false, sensitivity, {}, {})
                val stats = SessionStats(sensitivity)
                screen.begin(sensitivity)
                repeat(2) { stats.add(0.9f, null, 1_250_000) }
                stats.add(0.9f, VadEvent.SpeechStart, 1_250_000)
                screen.show(stats.snapshot(), sensitivity)
                for (message in listOf(R.string.error_mic_silenced, R.string.error_mic_unverified)) {
                    stats.finish()
                    screen.finish(stats.snapshot(), sensitivity, message)
                    layoutCompact(screen.root)
                    assertVisible(screen.root, activity.getString(R.string.mic_unavailable))
                    assertVisible(screen.root, activity.getString(message))
                    assertVisible(screen.root, "Xác suất —")
                    assertVisible(screen.root, "Bắt đầu", button = true)
                    assertFalse(descendants(screen.root).filterIsInstance<TextView>().any {
                        it.text.toString() == activity.getString(R.string.listening)
                    })
                    screen.begin(sensitivity)
                    layoutCompact(screen.root)
                    assertVisible(screen.root, "Đang khởi động…")
                }
            }
        }
    }

    @Test
    fun changingSensitivityClearsPreviousSessionAndUpdatesBothThresholds() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val screen = VadScreen(activity, false, Sensitivity.DEFAULT, {}, {})
                val stats = SessionStats(Sensitivity.DEFAULT)
                addSegment(stats)
                stats.finish()
                screen.finish(stats.snapshot(), Sensitivity.DEFAULT, R.string.stopped)
                layoutCompact(screen.root)
                assertVisible(screen.root, "0,10 giây")
                screen.selectSensitivity(Sensitivity.SENSITIVE)
                layoutCompact(screen.root)
                assertVisible(screen.root, "━ Bắt đầu 25 %")
                assertVisible(screen.root, "┄ Kết thúc 15 %")
                assertVisible(screen.root, "Độ nhạy · Nhạy")
                screen.selectSensitivity(Sensitivity.PRECISE)
                layoutCompact(screen.root)
                assertVisible(screen.root, "━ Bắt đầu 80 %")
                assertVisible(screen.root, "┄ Kết thúc 65 %")
                assertVisible(screen.root, "Độ nhạy · Ít báo nhầm")
                assertVisible(screen.root, "Xác suất —")
                assertVisible(screen.root, "0,00 giây")
                assertVisible(screen.root, "Chưa có đoạn nói đã kết thúc")
            }
        }
    }

    @Test
    fun chartGrowsWithAvailableHeightAndHistoryStaysIndependent() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val screen = VadScreen(activity, true, Sensitivity.DEFAULT, {}, {})
                val stats = SessionStats(Sensitivity.DEFAULT)
                repeat(8) { addSegment(stats) }
                stats.finish()
                screen.finish(stats.snapshot(), Sensitivity.DEFAULT, R.string.replay_finished)
                layoutCompact(screen.root)
                val graph = screen.root.findViewById<View>(R.id.probability_graph)
                val compactHeight = graph.height
                val compactHistoryHeight = scrollView(screen.root).height
                val density = graph.resources.displayMetrics.density
                assertTrue("Chart must have usable height on a small phone", compactHeight >= (80 * density + 0.5f).toInt())
                assertSummaryVisible(screen.root)
                layoutScreen(screen.root, 360, 740)
                assertTrue("Chart should use additional available space", graph.height > compactHeight)
                val history = scrollView(screen.root)
                val rows = history.getChildAt(0) as ViewGroup
                assertTrue("History should also grow", history.height > compactHistoryHeight)
                assertTrue("Tall screens should show at least three complete rows",
                    rows.getChildAt(2).bottom <= history.height)
                assertSummaryVisible(screen.root)
                val before = boundsInRoot(screen.root, graph)
                val scroll = scrollView(screen.root)
                scroll.scrollTo(0, scroll.getChildAt(0).height)
                val after = boundsInRoot(screen.root, graph)
                assertEquals(before, after)
            }
        }
    }

    @Test
    fun historyDrawsPartiallyVisibleRowsDuringNativeScrolling() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val screen = VadScreen(activity, true, Sensitivity.DEFAULT, {}, {})
                val stats = SessionStats(Sensitivity.DEFAULT)
                repeat(8) { addSegment(stats) }
                stats.finish()
                screen.finish(stats.snapshot(), Sensitivity.DEFAULT, R.string.replay_finished)
                layoutCompact(screen.root)
                val scroll = scrollView(screen.root)
                val rows = scroll.getChildAt(0) as ViewGroup
                val first = rows.getChildAt(0)
                first.setBackgroundColor(Color.MAGENTA)
                val viewport = boundsInRoot(screen.root, scroll)

                fun firstRowDrawn(): Boolean {
                    val bitmap = Bitmap.createBitmap(screen.root.width, screen.root.height, Bitmap.Config.ARGB_8888)
                    try {
                        screen.root.draw(Canvas(bitmap))
                        for (y in viewport.top until viewport.bottom) {
                            for (x in viewport.left until viewport.right) {
                                if (bitmap.getPixel(x, y) == Color.MAGENTA) return true
                            }
                        }
                        return false
                    } finally {
                        bitmap.recycle()
                    }
                }

                assertTrue("Full first row is visible", firstRowDrawn())
                scroll.scrollTo(0, first.height / 2)
                assertTrue(scroll.scrollY > 0 && scroll.scrollY < first.height)
                assertTrue("Partially visible first row must still be drawn", firstRowDrawn())
                assertSummaryVisible(screen.root)
            }
        }
    }

    @Test
    fun shortLandscapeKeepsReplayBannerControlsAndHistoryAccessible() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val screen = VadScreen(activity, true, Sensitivity.DEFAULT, {}, {})
                val stats = SessionStats(Sensitivity.DEFAULT)
                repeat(8) { addSegment(stats) }
                stats.finish()
                screen.finish(stats.snapshot(), Sensitivity.DEFAULT, R.string.replay_finished)
                layoutScreen(screen.root, 640, 320)
                assertVisible(screen.root, "REPLAY TỪ FILE - KHÔNG PHẢI MIC")
                assertVisible(screen.root, "Phát lại")
                assertVisible(screen.root, "Độ nhạy · Mặc định")
                assertVisible(screen.root, "Tổng thời gian nói")
                assertControlsShareRow(screen.root)
                val graph = screen.root.findViewById<View>(R.id.probability_graph)
                val scroll = scrollView(screen.root)
                val graphBounds = boundsInRoot(screen.root, graph)
                val historyBounds = boundsInRoot(screen.root, scroll)
                assertTrue("History belongs beside the dashboard", graphBounds.right <= historyBounds.left)
                assertTrue(scroll.canScrollVertically(1))
                scroll.scrollTo(0, scroll.getChildAt(0).height)
                assertVisible(screen.root, "0,00 giây")
            }
        }
    }

    private fun addSegment(stats: SessionStats) {
        repeat(2) { stats.add(0.9f, null, 1_250_000) }
        stats.add(0.9f, VadEvent.SpeechStart, 1_250_000)
        repeat(9) { stats.add(0.0f, null, 1_250_000) }
        stats.add(0.0f, VadEvent.SpeechEnd, 1_250_000)
    }

    private fun layoutCompact(root: ViewGroup) {
        // 320 x 640 dp, with 80 dp reserved for system bars/cutout.
        layoutScreen(root, 320, 560)
    }

    private fun layoutScreen(root: ViewGroup, widthDp: Int, heightDp: Int) {
        val density = root.resources.displayMetrics.density
        val width = (widthDp * density + 0.5f).toInt()
        val height = (heightDp * density + 0.5f).toInt()
        root.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
        )
        root.layout(0, 0, width, height)
    }

    private fun assertSummaryVisible(root: ViewGroup) {
        assertVisible(root, "Xác suất trong 10 giây gần nhất")
        assertVisible(root, "━ Bắt đầu 50 %")
        assertVisible(root, "┄ Kết thúc 35 %")
        assertVisible(root, "Xử lý mỗi frame ·", prefix = true)
        assertVisible(root, "Tổng thời gian nói")
        assertVisible(root, "Các đoạn nói gần đây")
    }

    private fun assertControlsShareRow(root: ViewGroup) {
        val buttons = descendants(root).filterIsInstance<Button>().toList()
        assertEquals(2, buttons.size)
        assertEquals(buttons[0].parent, buttons[1].parent)
        assertTrue("Controls must sit side by side", buttons[0].right <= buttons[1].left)
        assertTrue("Controls must overlap vertically", buttons[0].top < buttons[1].bottom &&
            buttons[1].top < buttons[0].bottom)
    }

    private fun scrollView(root: ViewGroup): ScrollView =
        root.findViewById(R.id.segment_history)

    private fun descendants(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                yieldAll(descendants(view.getChildAt(index)))
            }
        }
    }

    private fun boundsInRoot(root: ViewGroup, view: View): Rect = Rect().apply {
        // getDrawingRect includes the view's own scroll offset. The conversion
        // subtracts that offset, so the result stays at the actual viewport.
        view.getDrawingRect(this)
        root.offsetDescendantRectToMyCoords(view, this)
    }

    private fun assertVisible(root: ViewGroup, text: String, prefix: Boolean = false, button: Boolean = false) {
        val view = descendants(root).filterIsInstance<TextView>().firstOrNull {
            (!button || it is Button) && (if (prefix) it.text.startsWith(text) else it.text.toString() == text)
        } ?: throw AssertionError("Missing text: $text")
        assertEquals("Hidden text: $text", View.VISIBLE, view.visibility)
        assertTrue("Empty bounds: $text", view.width > 0 && view.height > 0)
        val textLayout = view.layout ?: throw AssertionError("Text was not laid out: $text")
        assertTrue("Empty text layout: $text", textLayout.lineCount > 0)
        assertTrue("Vertically clipped text: $text",
            textLayout.height + view.compoundPaddingTop + view.compoundPaddingBottom <= view.height)
        assertEquals("Text cut off: $text", view.text.length, textLayout.getLineEnd(textLayout.lineCount - 1))
        for (line in 0 until textLayout.lineCount) {
            assertEquals("Ellipsized text: $text", 0, textLayout.getEllipsisCount(line))
        }

        val bounds = boundsInRoot(root, view)
        assertTrue("Outside screen: $text ($bounds)", Rect(0, 0, root.width, root.height).contains(bounds))

        // The root can contain a label even when its scroll viewport clips it.
        for (scroll in generateSequence(view.parent) { it.parent }.filterIsInstance<ScrollView>()) {
            val viewport = boundsInRoot(root, scroll)
            assertTrue("Clipped by scroll viewport: $text ($bounds / $viewport)", viewport.contains(bounds))
        }
    }
}
