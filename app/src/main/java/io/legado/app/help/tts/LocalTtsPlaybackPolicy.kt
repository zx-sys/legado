package io.legado.app.help.tts

/**
 * 本地 TTS 播放缓冲策略：开播前预缓冲、欠载后等补数再恢复。
 * 纯计算，便于回归验证阈值口径。
 */
class LocalTtsPlaybackPolicy(
    private val sampleRate: Int,
    private val prebufferMs: Long = DEFAULT_PREBUFFER_MS,
    private val resumeMs: Long = DEFAULT_RESUME_MS,
) {

    fun prebufferFrames(): Long = frames(prebufferMs)

    fun resumeFrames(): Long = frames(resumeMs)

    /** 队列里攒够预缓冲音频才开播；合成已结束的短段有一帧即可开播。 */
    fun canStartPlayback(bufferedFrames: Long, producerFinished: Boolean): Boolean {
        if (bufferedFrames <= 0L) return false
        return bufferedFrames >= prebufferFrames() || producerFinished
    }

    /** 欠载暂停后，等缓冲回到恢复阈值（或合成已结束）再继续。 */
    fun canResumeAfterStarvation(bufferedFrames: Long, producerFinished: Boolean): Boolean {
        if (bufferedFrames <= 0L) return false
        return bufferedFrames >= resumeFrames() || producerFinished
    }

    private fun frames(ms: Long): Long =
        (sampleRate.toLong() * ms / 1000L).coerceAtLeast(1L)

    companion object {
        const val DEFAULT_PREBUFFER_MS = 1_500L
        const val DEFAULT_RESUME_MS = 800L
    }
}
