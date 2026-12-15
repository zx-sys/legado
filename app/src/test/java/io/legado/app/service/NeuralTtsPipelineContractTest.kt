package io.legado.app.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 本地 TTS 播放管线契约：合成回调只入队，播放由独立写线程预缓冲后消费，
 * 欠载时暂停音轨而不是让 AudioFlinger 移除并丢弃缓冲。
 */
class NeuralTtsPipelineContractTest {

    private val service by lazy {
        listOf(
            File("src/main/java/io/legado/app/service/NeuralTtsReadAloudService.kt"),
            File("app/src/main/java/io/legado/app/service/NeuralTtsReadAloudService.kt")
        ).first(File::isFile).readText()
    }

    @Test
    fun synthesisCallbackOnlyEnqueuesAudio() {
        val callback = service.substringAfter("val callback = FloatCallback(")
            .substringBefore("engine.generateWithConfigAndCallback")
        assertTrue(callback.contains("queue.offer(samples, QUEUE_OFFER_WAIT_MS)"))
        assertTrue(callback.contains("progressTracker.addFrames(samples.size)"))
        assertFalse(callback.contains("currentTrack.write"))
        assertFalse(callback.contains("audioTrack"))
    }

    @Test
    fun writerStartsPlaybackAfterPrebufferAndPausesOnStarvation() {
        assertTrue(service.contains("private fun startWriter("))
        assertTrue(service.contains("policy.canStartPlayback(queue.bufferedFrames(), producerFinished)"))
        assertTrue(service.contains("track.pause()"))
        assertTrue(service.contains("policy.canResumeAfterStarvation("))
        assertTrue(service.contains("track.playbackHeadPosition.toLong()"))
    }

    @Test
    fun stopReleasesQueueAndWriter() {
        val stop = service.substringAfter("override fun playStop()").substringBefore("override fun pauseReadAloud")
        assertTrue(stop.contains("writerJob?.cancel()"))
        assertTrue(stop.contains("audioQueue.close()"))
        assertTrue(stop.contains("audioQueue.clear()"))
        assertTrue(stop.contains("releaseAudioTrack()"))
    }

    @Test
    fun trackBufferCoversPrebufferWindow() {
        assertTrue(service.contains("val prebufferBytes = sampleRate * TRACK_BUFFER_SECONDS * 4"))
        assertTrue(service.contains("maxOf(minBuffer * 4, prebufferBytes)"))
    }

    @Test
    fun highlightProgressIsAnnouncedPerParagraphLikeSystemTts() {
        val ticker = service.substringAfter("private fun startProgressTicker")
            .substringBefore("private suspend fun waitPlaybackDrained")
        assertTrue(ticker.contains("var lastAnnouncedParagraph = -1"))
        assertTrue(ticker.contains("if (played.paragraphIndex != lastAnnouncedParagraph)"))
        assertTrue(ticker.contains("upTtsProgress(played.charStart)"))
        assertFalse(ticker.contains("upTtsProgress(played.charPosition)"))

        val paused = service.substringAfter("private fun emitPausedProgress")
            .substringBefore("override fun resumeReadAloud")
        assertTrue(paused.contains("upTtsProgress(played.charStart)"))
        assertFalse(paused.contains("upTtsProgress(played.charPosition)"))
    }

    @Test
    fun speedIsAppliedAtPlaybackLayerInsteadOfModelLengthScale() {
        assertTrue(service.contains("const val SYNTHESIS_SPEED = 1f"))
        assertTrue(service.contains("private fun synthesisSpeed(): Float = SYNTHESIS_SPEED"))
        assertTrue(service.contains("private fun playbackSpeed(): Float = localTtsPlaybackSpeed(AppConfig.speechRatePlay)"))
        assertTrue(service.contains("track.playbackParams = PlaybackParams().setSpeed(speed).setPitch(1f)"))
        assertTrue(service.contains("applyPlaybackSpeed(track)"))
        assertFalse(service.contains("speed = speechSpeed()"))
    }
}
