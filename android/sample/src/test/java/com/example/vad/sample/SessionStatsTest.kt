package com.example.vad.sample

import com.example.vad.VadEvent
import com.example.vad.VadEventDetector

fun main() {
    sensitivityPresetsMatchRequiredParameters()
    segmentUsesConfirmedRunBoundaries()
    eofClosesOpenSegmentAtRealSampleCount()
    selectedSensitivityChangesEndBoundary()
    historyRetainsRecentFramesInOrder()
    oldSegmentsStillContributeToTotal()
    liveTotalNeverDecreases()
    eofDuringUnconfirmedSilenceClosesAtElapsed()
    micPolicyRequiresVerifiedAccess()
    micPolicyInterruptionIsTerminal()
    micPolicyLossIsTerminal()
    println("8 SessionStats and 3 microphone policy checks passed")
}

private fun sensitivityPresetsMatchRequiredParameters() {
    check(Sensitivity.DEFAULT.start == 0.50f)
    check(Sensitivity.DEFAULT.end == 0.35f)
    check(Sensitivity.DEFAULT.speechFrames == 3)
    check(Sensitivity.DEFAULT.silenceFrames == 10)
    check(Sensitivity.SENSITIVE.start == 0.25f)
    check(Sensitivity.SENSITIVE.end == 0.15f)
    check(Sensitivity.SENSITIVE.speechFrames == 3)
    check(Sensitivity.SENSITIVE.silenceFrames == 15)
}

private fun segmentUsesConfirmedRunBoundaries() {
    val stats = SessionStats(Sensitivity.DEFAULT)
    repeat(2) { stats.add(0f, null, 10) }
    repeat(2) { stats.add(0.9f, null, 10) }
    check(!stats.snapshot().speaking)
    stats.add(0.9f, VadEvent.SpeechStart, 20)
    check(stats.snapshot().speaking)
    check(stats.snapshot().totalSpeech == 1536L)
    check(stats.snapshot().processingNanos == 20L)
    repeat(9) { stats.add(0f, null, 10) }
    stats.add(0f, VadEvent.SpeechEnd, 10)
    val snapshot = stats.snapshot()
    check(!snapshot.speaking)
    check(snapshot.segments == listOf(SpeechSegment(1024L, 2560L)))
    check(snapshot.totalSpeech == 1536L)
}

private fun eofClosesOpenSegmentAtRealSampleCount() {
    val stats = SessionStats(Sensitivity.DEFAULT)
    repeat(2) { stats.add(0.9f, null, 10) }
    stats.add(0.9f, VadEvent.SpeechStart, 10)
    stats.add(0.9f, null, 10, samples = 17)
    stats.finish()
    stats.finish()
    stats.add(0f, null, 10)
    val snapshot = stats.snapshot()
    check(!snapshot.speaking)
    check(snapshot.elapsed == 1553L)
    check(snapshot.totalSpeech == 1553L)
    check(snapshot.segments == listOf(SpeechSegment(0L, 1553L)))
}

private fun selectedSensitivityChangesEndBoundary() {
    val stats = SessionStats(Sensitivity.SENSITIVE)
    repeat(2) { stats.add(0.3f, null, 10) }
    stats.add(0.3f, VadEvent.SpeechStart, 10)
    repeat(14) { stats.add(0f, null, 10) }
    stats.add(0f, VadEvent.SpeechEnd, 10)
    check(stats.snapshot().segments.single().duration == 1536L)
}

private fun historyRetainsRecentFramesInOrder() {
    val stats = SessionStats(Sensitivity.DEFAULT)
    repeat(1000) { stats.add(it / 1000f, null, it.toLong()) }
    val snapshot = stats.snapshot()
    check(snapshot.probabilities.size == 313)
    check(snapshot.probabilities.first() == 0.687f)
    check(snapshot.probabilities.last() == 0.999f)
    check(snapshot.timestamps.first() == 688L * 512)
    check(snapshot.timestamps.last() == 1000L * 512)
    stats.add(1f, null, 1000)
    check(snapshot.probabilities.first() == 0.687f)
    check(snapshot.probabilities.last() == 0.999f)
}

private fun oldSegmentsStillContributeToTotal() {
    val stats = SessionStats(Sensitivity.DEFAULT)
    repeat(20) {
        repeat(2) { stats.add(1f, null, 10) }
        stats.add(1f, VadEvent.SpeechStart, 10)
        repeat(9) { stats.add(0f, null, 10) }
        stats.add(0f, VadEvent.SpeechEnd, 10)
    }
    val snapshot = stats.snapshot()
    check(snapshot.segments.size == 8)
    check(snapshot.segments.first().start == 19L * 13 * 512)
    check(snapshot.totalSpeech == 20L * 3 * 512)
}


private fun liveTotalNeverDecreases() {
    for (sensitivity in Sensitivity.entries) {
        val stats = SessionStats(sensitivity)
        val detector = VadEventDetector(
            sensitivity.start, sensitivity.end, sensitivity.speechFrames, sensitivity.silenceFrames,
        )
        var previous = 0L
        fun feed(probability: Float) {
            stats.add(probability, detector.feed(probability), 10)
            val total = stats.snapshot().totalSpeech
            check(total >= previous) { "Speech total decreased: $previous -> $total" }
            previous = total
        }

        repeat(sensitivity.speechFrames) { feed(1f) }
        check(previous == 1536L)
        // A brief pause is included in the segment once speech recovers.
        repeat(sensitivity.silenceFrames - 1) {
            feed(0f)
            check(previous == 1536L)
        }
        feed(sensitivity.end) // Equality breaks the below-threshold run.
        val expected = (3L + sensitivity.silenceFrames) * FRAME_SAMPLES
        check(previous == expected)
        repeat(sensitivity.silenceFrames) {
            feed(0f)
            check(previous == expected)
        }
        val snapshot = stats.snapshot()
        check(!snapshot.speaking)
        check(snapshot.segments.single().duration == expected)
        check(snapshot.totalSpeech == expected)
        stats.finish()
        check(stats.snapshot().totalSpeech == expected)
    }
}

private fun eofDuringUnconfirmedSilenceClosesAtElapsed() {
    val stats = SessionStats(Sensitivity.DEFAULT)
    repeat(2) { stats.add(1f, null, 10) }
    stats.add(1f, VadEvent.SpeechStart, 10)
    stats.add(0f, null, 10)
    stats.add(0f, null, 10, samples = 17)
    check(stats.snapshot().totalSpeech == 1536L)
    stats.finish()
    val snapshot = stats.snapshot()
    check(snapshot.totalSpeech == 2065L)
    check(snapshot.segments.single() == SpeechSegment(0L, 2065L))
}

private fun micPolicyRequiresVerifiedAccess() {
    val tracker = MicAccessTracker()
    check(tracker.state == MicAccess.PENDING)
    tracker.observe(null)
    check(tracker.state == MicAccess.PENDING)
    check(!tracker.publishIfAvailable { error("unverified frame published") })
    tracker.observe(false)
    check(tracker.state == MicAccess.AVAILABLE)
    var published = false
    check(tracker.publishIfAvailable { published = true })
    check(published)
    // Quiet PCM is unrelated to system policy.
    val stats = SessionStats(Sensitivity.DEFAULT)
    repeat(100) { stats.add(0f, null, 10) }
    check(tracker.state == MicAccess.AVAILABLE)
}

private fun micPolicyInterruptionIsTerminal() {
    val initial = MicAccessTracker()
    initial.observe(true)
    check(initial.state == MicAccess.SILENCED)
    initial.observe(false)
    check(initial.state == MicAccess.SILENCED)

    val ongoing = MicAccessTracker()
    ongoing.observe(false)
    ongoing.observe(true)
    ongoing.observe(null)
    ongoing.observe(false)
    check(ongoing.state == MicAccess.SILENCED)
    check(!ongoing.publishIfAvailable { error("silenced frame published") })
    // Retry starts a new stream with a new tracker.
    val restarted = MicAccessTracker()
    restarted.observe(false)
    check(restarted.state == MicAccess.AVAILABLE)
}

private fun micPolicyLossIsTerminal() {
    val tracker = MicAccessTracker()
    tracker.observe(false)
    tracker.observe(null)
    check(tracker.state == MicAccess.LOST)
    check(!tracker.publishIfAvailable { error("lost stream frame published") })
    tracker.observe(false)
    check(tracker.state == MicAccess.LOST)
}
