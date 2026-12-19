package com.example.vad

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

class CaptureHealthTest {
    private fun assertCode(expected: RealtimeVadErrorCode, action: () -> Unit) {
        assertEquals(expected, assertThrows(RealtimeVadException::class.java) { action() }.code)
    }

    @Test fun detectsPermissionRevocationMicBusyAndSilenced() {
        val health = CaptureHealth(0)
        health.checkRecording(permission = true, recording = true, silenced = false, nowMs = 0)
        assertCode(RealtimeVadErrorCode.PERMISSION_DENIED) {
            health.checkRecording(permission = false, recording = true, silenced = true, nowMs = 0)
        }
        assertCode(RealtimeVadErrorCode.MIC_UNAVAILABLE) {
            health.checkRecording(permission = true, recording = false, silenced = false, nowMs = 0)
        }
        assertCode(RealtimeVadErrorCode.MIC_SILENCED) {
            health.checkRecording(permission = true, recording = true, silenced = true, nowMs = 0)
        }
    }

    @Test fun recordingConfigurationMustBeVerifiedAndRemainAvailable() {
        val health = CaptureHealth(0)
        assertFalse(health.checkRecording(true, true, null, 0))
        assertFalse(health.checkRecording(true, true, null, 1999))
        assertCode(RealtimeVadErrorCode.MIC_UNVERIFIED) { health.checkRecording(true, true, null, 2000) }
        val confirmed = CaptureHealth(0)
        assertTrue(confirmed.checkRecording(true, true, false, 100))
        assertCode(RealtimeVadErrorCode.MIC_UNVERIFIED) { confirmed.checkRecording(true, true, null, 101) }
    }

    @Test fun policyVerificationDoesNotDependOnQuietPcm() {
        val health = CaptureHealth(0)
        assertFalse(health.checkRecording(true, true, null, 0))
        assertTrue(health.checkRecording(true, true, false, 100))
        var frames = 0
        val assembler = PcmFrameAssembler(16000) { frame, _ ->
            assertTrue(frame.all { it == 0f })
            assertTrue(health.checkRecording(true, true, false, 100))
            frames++
        }
        assembler.accept(ShortArray(512 * 100), 512 * 100)
        assertEquals(100, frames)
    }

    @Test fun routeChangeOrDisconnectEndsStream() {
        val health = CaptureHealth(0)
        health.checkRoute(null)
        health.checkRoute(1)
        health.checkRoute(1)
        assertCode(RealtimeVadErrorCode.AUDIO_ROUTE_CHANGED) { health.checkRoute(2) }
        assertCode(RealtimeVadErrorCode.AUDIO_ROUTE_CHANGED) { health.checkRoute(null) }
        CaptureHealth(0).checkRoute(2)
    }

    @Test fun readErrorsAndStalledCaptureAreTyped() {
        val health = CaptureHealth(0)
        health.checkRead(0, 1999) { true }
        health.checkRead(320, 2000) { true }
        health.checkRead(0, 3999) { true }
        assertCode(RealtimeVadErrorCode.MIC_UNAVAILABLE) { health.checkRead(0, 4000) { true } }
        assertCode(RealtimeVadErrorCode.PERMISSION_DENIED) { health.checkRead(-3, 4000) { false } }
        assertCode(RealtimeVadErrorCode.AUDIO_READ_FAILED) { health.checkRead(-6, 4000) { true } }
    }
}
