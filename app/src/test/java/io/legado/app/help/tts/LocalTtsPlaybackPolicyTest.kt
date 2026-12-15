package io.legado.app.help.tts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalTtsPlaybackPolicyTest {

    @Test
    fun thresholdsAreFramesPerSecondBased() {
        val policy = LocalTtsPlaybackPolicy(sampleRate = 24_000)
        assertEquals(36_000L, policy.prebufferFrames())
        assertEquals(19_200L, policy.resumeFrames())

        val other = LocalTtsPlaybackPolicy(sampleRate = 16_000)
        assertEquals(24_000L, other.prebufferFrames())
        assertEquals(12_800L, other.resumeFrames())
    }

    @Test
    fun playbackStartsOnlyAfterPrebufferOrProducerFinished() {
        val policy = LocalTtsPlaybackPolicy(sampleRate = 24_000)
        assertFalse(policy.canStartPlayback(0, producerFinished = false))
        assertFalse(policy.canStartPlayback(35_999, producerFinished = false))
        assertTrue(policy.canStartPlayback(36_000, producerFinished = false))

        // 短段合成完但音频不足预缓冲，也要能开播
        assertFalse(policy.canStartPlayback(0, producerFinished = true))
        assertTrue(policy.canStartPlayback(1, producerFinished = true))
    }

    @Test
    fun resumedPlaybackWaitsForResumeThresholdUnlessProducerFinished() {
        val policy = LocalTtsPlaybackPolicy(sampleRate = 24_000)
        assertFalse(policy.canResumeAfterStarvation(0, producerFinished = false))
        assertFalse(policy.canResumeAfterStarvation(19_199, producerFinished = false))
        assertTrue(policy.canResumeAfterStarvation(19_200, producerFinished = false))
        assertTrue(policy.canResumeAfterStarvation(1, producerFinished = true))
    }

    @Test
    fun customThresholdsAreHonored() {
        val policy = LocalTtsPlaybackPolicy(
            sampleRate = 1_000,
            prebufferMs = 500,
            resumeMs = 200,
        )
        assertEquals(500L, policy.prebufferFrames())
        assertEquals(200L, policy.resumeFrames())
        assertFalse(policy.canStartPlayback(499, producerFinished = false))
        assertTrue(policy.canStartPlayback(500, producerFinished = false))
    }
}
