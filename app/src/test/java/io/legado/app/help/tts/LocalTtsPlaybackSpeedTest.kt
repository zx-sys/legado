package io.legado.app.help.tts

import org.junit.Assert.assertEquals
import org.junit.Test

class LocalTtsPlaybackSpeedTest {

    @Test
    fun mapsSpeechRateToPlaybackSpeed() {
        assertEquals(1.0f, localTtsPlaybackSpeed(5), 0.001f)
        assertEquals(1.5f, localTtsPlaybackSpeed(10), 0.001f)
        assertEquals(2.0f, localTtsPlaybackSpeed(15), 0.001f)
    }

    @Test
    fun clampsToSupportedRange() {
        assertEquals(0.5f, localTtsPlaybackSpeed(0), 0.001f)
        assertEquals(0.5f, localTtsPlaybackSpeed(-5), 0.001f)
        assertEquals(2.0f, localTtsPlaybackSpeed(30), 0.001f)
    }
}
