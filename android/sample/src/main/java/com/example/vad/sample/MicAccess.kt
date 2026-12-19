package com.example.vad.sample

/** System capture policy, independent of the PCM values or model probability. */
internal enum class MicAccess {
    PENDING, AVAILABLE, SILENCED, LOST,
}

internal class MicAccessTracker {
    @Volatile
    var state = MicAccess.PENDING
        private set

    @Synchronized
    fun observe(silenced: Boolean?) {
        // A policy interruption ends this stream, even if Android subsequently
        // grants access again. The next start must use a fresh model state.
        if (state == MicAccess.SILENCED || state == MicAccess.LOST) return
        state = when (silenced) {
            true -> MicAccess.SILENCED
            false -> MicAccess.AVAILABLE
            null -> if (state == MicAccess.AVAILABLE) MicAccess.LOST else MicAccess.PENDING
        }
    }

    // Serialize publication with policy changes: once a blocking callback is
    // observed, no later frame may reach the session statistics.
    @Synchronized
    fun publishIfAvailable(publish: () -> Unit): Boolean {
        if (state != MicAccess.AVAILABLE) return false
        publish()
        return true
    }
}