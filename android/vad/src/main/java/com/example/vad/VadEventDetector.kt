package com.example.vad

sealed class VadEvent {
    data object SpeechStart : VadEvent()
    data object SpeechEnd : VadEvent()
}

class VadEventDetector(
    private val startThreshold: Float = 0.5f,
    private val endThreshold: Float = 0.35f,
    private val minSpeechFrames: Int = 3,
    private val minSilenceFrames: Int = 10,
) {
    init {
        require(startThreshold in 0f..1f && endThreshold in 0f..startThreshold)
        require(minSpeechFrames > 0 && minSilenceFrames > 0)
    }
    private var speech = false
    private var count = 0

    fun feed(probability: Float): VadEvent? {
        require(probability.isFinite() && probability >= 0f && probability <= 1f)
        val qualifies = if (speech) probability < endThreshold else probability >= startThreshold
        count = if (qualifies) count + 1 else 0
        val limit = if (speech) minSilenceFrames else minSpeechFrames
        if (count < limit) return null
        count = 0
        speech = !speech
        return if (speech) VadEvent.SpeechStart else VadEvent.SpeechEnd
    }
    fun reset() { speech = false; count = 0 }
}
