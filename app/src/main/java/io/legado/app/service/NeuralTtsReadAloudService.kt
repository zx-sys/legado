package io.legado.app.service

import android.app.PendingIntent
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.PlaybackParams
import com.k2fsa.sherpa.onnx.GenerationConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import io.legado.app.constant.AppLog
import io.legado.app.constant.AppPattern
import io.legado.app.help.MediaHelp
import io.legado.app.help.config.AppConfig
import io.legado.app.help.coroutine.Coroutine
import io.legado.app.help.tts.LocalTtsAudioQueue
import io.legado.app.help.tts.LocalTtsConfigFactory
import io.legado.app.help.tts.LocalTtsPlaybackPolicy
import io.legado.app.help.tts.LocalTtsProgressTracker
import io.legado.app.help.tts.RemoteTtsEngines
import io.legado.app.help.tts.localTtsPlaybackSpeed
import io.legado.app.help.tts.parseTtsSelection
import io.legado.app.model.ReadAloud
import io.legado.app.model.ReadBook
import io.legado.app.utils.servicePendingIntent
import io.legado.app.utils.toastOnUi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong

/**
 * 本地神经 TTS 朗读，引擎与音色由后台目录下发，支持 vits / kokoro / matcha。
 *
 * 合成线程只把音频推进 [LocalTtsAudioQueue]，独立写线程预缓冲后再开播；
 * 队列见底时写线程主动暂停音轨等补数，避免 AudioFlinger 因欠载移除音轨并丢弃缓冲。
 */
class NeuralTtsReadAloudService : BaseReadAloudService() {

    @Volatile
    private var tts: OfflineTts? = null

    @Volatile
    private var ttsReady = false

    @Volatile
    private var audioTrack: AudioTrack? = null

    @Volatile
    private var stopRequested = false

    @Volatile
    private var destroyed = false

    private var ttsLoading = false
    private var pendingPlay = false
    private var speakerId = 0
    private var ttsInitJob: Coroutine<*>? = null
    private var speakJob: Coroutine<*>? = null
    private var writerJob: Coroutine<*>? = null
    private var progressJob: Coroutine<*>? = null
    private val playbackSessionId = AtomicLong()
    private val progressTracker = LocalTtsProgressTracker()
    private var audioQueue = LocalTtsAudioQueue(1)
    private var playbackPolicy = LocalTtsPlaybackPolicy(24_000)

    /** 合成端已结束（章内容全部产出）；写线程据此判断收尾与欠载恢复。 */
    @Volatile
    private var producerFinished = false

    /** 已交给 AudioTrack 的帧数，用于开播预缓冲与欠载判定。 */
    @Volatile
    private var writtenFrames = 0L

    @Volatile
    private var writerFailed = false

    override fun play() {
        
        if (contentList.isEmpty()) {
            AppLog.putDebug("朗读列表为空")
            
            if (ReadAloud.isReadingBook(ReadBook.book?.bookUrl)) {
                ReadBook.readAloud()
            } else {
                AppLog.putDebug("会话书与当前阅读书不一致, 跳过重启")
                pauseReadAloud()
            }
            return
        }
        if (!ttsReady) {
            
            pendingPlay = true
            initTts()
            return
        }
        val engine = tts ?: run {
            
            return
        }
        pendingPlay = false
        if (!requestFocus()) {
            
            return
        }
        super.play()
        MediaHelp.playSilentSound(this)
        startPlayback(engine)
    }

    private fun initTts() {
        if (tts != null || ttsLoading) return
        val selection = parseTtsSelection(ReadAloud.ttsEngine)
        val engineInfo = selection?.code?.let { RemoteTtsEngines.installedEngine(it) }
        if (engineInfo == null || !RemoteTtsEngines.isInstalled(engineInfo)) {
            
            pendingPlay = false
            toastOnUi("本地语音包未下载，请先在朗读引擎中下载")
            stopSelf()
            return
        }
        
        speakerId = selection.sid.coerceIn(0, RemoteTtsEngines.speakers(engineInfo).lastIndex)
        ttsLoading = true
        toastOnUi("正在加载本地语音模型…")
        ttsInitJob = execute {
            OfflineTts(
                assetManager = null,
                config = LocalTtsConfigFactory.create(engineInfo),
            )
        }.onSuccess { engine ->
            ttsLoading = false
            if (destroyed) {
                engine.release()
                return@onSuccess
            }
            tts = engine
            ttsReady = true
            
            if (pendingPlay && !pause) {
                pendingPlay = false
                play()
            }
        }.onError {
            ttsLoading = false
            pendingPlay = false
            
            AppLog.put("初始化本地 TTS 失败\n${it.localizedMessage}", it, true)
            toastOnUi("本地语音模型加载失败：${it.localizedMessage}")
        }
    }

    private fun startPlayback(engine: OfflineTts) {
        val sessionId = playbackSessionId.incrementAndGet()
        stopRequested = false
        speakJob?.cancel()
        writerJob?.cancel()
        progressJob?.cancel()
        progressTracker.reset()
        releaseAudioTrack()
        val sampleRate = engine.sampleRate()
        val track = runCatching { createAudioTrack(sampleRate) }.getOrElse {
            
            AppLog.put("创建 AudioTrack 失败\n${it.localizedMessage}", it, true)
            return
        }
        audioTrack = track
        producerFinished = false
        writtenFrames = 0L
        writerFailed = false
        audioQueue = LocalTtsAudioQueue(sampleRate.toLong() * MAX_BUFFERED_SECONDS)
        playbackPolicy = LocalTtsPlaybackPolicy(sampleRate)
        startProgressTicker(sessionId)
        startWriter(sessionId, track, sampleRate)

        val startSpeak = nowSpeak
        val startPos = paragraphStartPos
        val speechChapter = textChapter ?: return
        val paragraphs = speechChapter.getParagraphs(readAloudByPage)
        val content = contentList
        val speed = synthesisSpeed()
        

        val queue = audioQueue
        speakJob = execute {
            try {
                for (i in startSpeak until content.size) {
                    ensureActive()
                    if (!isCurrent(sessionId)) return@execute
                    while (pause && isRun) {
                        delay(200L)
                    }
                    if (!isRun) return@execute
                    val paragraphText = content[i]
                    val paragraph = paragraphs.getOrNull(i) ?: continue
                    val firstOffset = if (i == startSpeak) {
                        startPos.coerceIn(0, paragraphText.length)
                    } else {
                        0
                    }
                    val text = paragraphText.substring(firstOffset)
                    val chunkStart = paragraph.chapterPosition + firstOffset

                    if (text.matches(AppPattern.notReadAloudRegex)) {
                        continue
                    }
                    val speakText = text.replace(AppPattern.notReadAloudRegex, "")
                    if (speakText.isBlank()) {
                        continue
                    }

                    progressTracker.startSegment(i, chunkStart, text.length)
                    val callback = FloatCallback(fun(samples: FloatArray): Int {
                        if (stopRequested || !isCurrent(sessionId) || !isRun) return 0
                        var queued = false
                        while (!queued) {
                            if (stopRequested || !isCurrent(sessionId) || !isRun) return 0
                            queued = queue.offer(samples, QUEUE_OFFER_WAIT_MS)
                        }
                        progressTracker.addFrames(samples.size)
                        return 1
                    })
                    engine.generateWithConfigAndCallback(
                        text = speakText,
                        config = GenerationConfig(sid = speakerId, speed = speed),
                        callback = callback,
                    )
                    if (writerFailed || !isCurrent(sessionId) || !isRun) {
                        return@execute
                    }
                }
                
                queue.close()
                // 章末先把缓冲里的音频放完，再切下一章，避免最后一句被 flush 截断。
                if (isCurrent(sessionId) && isRun) {
                    waitWriterDrained(sessionId)
                }
                if (isCurrent(sessionId) && isRun) {
                    waitPlaybackDrained(sessionId, sampleRate)
                }
                if (isCurrent(sessionId) && isRun) {
                    withContext(Dispatchers.Main) {
                        nextChapter(auto = true)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                AppLog.put("本地 TTS 朗读出错\n${e.localizedMessage}", e, true)
            } finally {
                queue.close()
            }
        }.onError {
            if (it !is CancellationException) {
                AppLog.put("本地 TTS 朗读任务出错\n${it.localizedMessage}", it, true)
            }
        }
    }

    /**
     * 写线程：把队列里的音频灌入 AudioTrack。
     * 开播前先写入预缓冲；队列见底且音轨已播完时暂停音轨等补数，避免系统按欠载移除音轨。
     */
    private fun startWriter(sessionId: Long, track: AudioTrack, sampleRate: Int) {
        val queue = audioQueue
        val policy = playbackPolicy
        writerJob = execute {
            var started = false
            var pending: FloatArray? = null
            var pendingOffset = 0
            while (isCurrent(sessionId) && isRun) {
                if (pause) {
                    delay(WRITER_IDLE_POLL_MS)
                    continue
                }
                if (!started) {
                    if (producerFinished && queue.bufferedFrames() == 0L) {
                        return@execute
                    }
                    if (policy.canStartPlayback(queue.bufferedFrames(), producerFinished)) {
                        runCatching { track.play() }
                        applyPlaybackSpeed(track)
                        started = true
                    } else {
                        delay(WRITER_PREBUFFER_POLL_MS)
                        continue
                    }
                } else if (pending == null && queue.bufferedFrames() == 0L) {
                    if (producerFinished) return@execute
                    val head = runCatching { track.playbackHeadPosition.toLong() }
                        .getOrDefault(0L)
                    if (head >= writtenFrames) {
                        runCatching { track.pause() }
                        while (isCurrent(sessionId) && isRun && !pause && !producerFinished &&
                            !policy.canResumeAfterStarvation(
                                queue.bufferedFrames(), producerFinished
                            )
                        ) {
                            delay(WRITER_PREBUFFER_POLL_MS)
                        }
                        if (!isCurrent(sessionId) || !isRun) return@execute
                        if (!pause) {
                            runCatching { track.play() }
                            
                        }
                        continue
                    }
                }

                val chunk: FloatArray
                val taken = if (pending == null) queue.take(WRITER_IDLE_POLL_MS) else null
                if (pending != null) {
                    chunk = pending
                } else if (taken != null) {
                    chunk = taken
                    pendingOffset = 0
                } else {
                    if (producerFinished && queue.bufferedFrames() == 0L) {
                        return@execute
                    }
                    continue
                }
                var offset = pendingOffset
                var bufferFull = false
                while (offset < chunk.size) {
                    if (stopRequested || !isCurrent(sessionId) || !isRun) return@execute
                    if (pause) break
                    val written = runCatching {
                        track.write(
                            chunk,
                            offset,
                            chunk.size - offset,
                            AudioTrack.WRITE_NON_BLOCKING
                        )
                    }.getOrElse { -1 }
                    if (written < 0) {
                        writerFailed = true
                        
                        return@execute
                    }
                    if (written == 0) {
                        bufferFull = true
                        break
                    }
                    offset += written
                    writtenFrames += written
                }
                if (offset >= chunk.size) {
                    pending = null
                    pendingOffset = 0
                } else {
                    pending = chunk
                    pendingOffset = offset
                }
                if (bufferFull) {
                    delay(WRITER_WRITE_WAIT_MS)
                } else if (pending != null) {
                    // 暂停中断了写入：保留剩余音频，恢复后继续
                    delay(WRITER_IDLE_POLL_MS)
                }
            }
        }
    }

    private suspend fun waitWriterDrained(sessionId: Long) {
        while (isCurrent(sessionId) && isRun && !writerFailed &&
            writtenFrames < progressTracker.synthesizedFrames()
        ) {
            delay(WRITER_PREBUFFER_POLL_MS)
        }
    }

    /**
     * 进度以 AudioTrack 播放头为准：合成比实时快，写入帧数会领先实际播放位置。
     * 高亮与系统 TTS 保持一致：进度按段落发布（颜色覆盖整段），段内只更新续读用的精确位置。
     */
    private fun startProgressTicker(sessionId: Long) {
        progressJob = execute {
            var lastAnnouncedParagraph = -1
            while (isCurrent(sessionId) && isRun) {
                if (!pause) {
                    val track = audioTrack
                    val playhead = track?.let {
                        runCatching { it.playbackHeadPosition.toLong() }.getOrDefault(-1L)
                    } ?: -1L
                    if (playhead >= 0L) {
                        progressTracker.locate(playhead)?.let { played ->
                            nowSpeak = played.paragraphIndex
                            paragraphStartPos = played.offsetInParagraph
                            readAloudNumber = played.charPosition
                            if (played.paragraphIndex != lastAnnouncedParagraph) {
                                lastAnnouncedParagraph = played.paragraphIndex
                                upTtsProgress(played.charStart)
                            }
                        }
                    }
                }
                delay(PROGRESS_INTERVAL_MS)
            }
            
        }
    }

    private suspend fun waitPlaybackDrained(sessionId: Long, sampleRate: Int) {
        val target = progressTracker.synthesizedFrames()
        var playingElapsed = 0L
        
        while (isCurrent(sessionId) && isRun) {
            val track = audioTrack ?: run {
                
                return
            }
            val playhead = runCatching { track.playbackHeadPosition.toLong() }.getOrDefault(-1L)
            if (playhead < 0L || playhead >= target) {
                AppLog.putDebug("本地 TTS 章末排空 playhead=$playhead/$target")
                
                return
            }
            if (!pause) {
                playingElapsed += DRAIN_POLL_MS
                val timeout = LocalTtsProgressTracker.drainTimeoutMs(target - playhead, sampleRate)
                if (playingElapsed > timeout) {
                    
                    return
                }
            }
            delay(DRAIN_POLL_MS)
        }
        
    }

    override fun playStop() {
        
        playbackSessionId.incrementAndGet()
        stopRequested = true
        speakJob?.cancel()
        speakJob = null
        writerJob?.cancel()
        writerJob = null
        progressJob?.cancel()
        progressJob = null
        progressTracker.reset()
        audioQueue.close()
        audioQueue.clear()
        releaseAudioTrack()
    }

    override fun pauseReadAloud(abandonFocus: Boolean) {
        
        super.pauseReadAloud(abandonFocus)
        audioTrack?.let { track ->
            runCatching { track.pause() }
            emitPausedProgress(track)
            if (track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                AppLog.putDebug("本地TTS暂停后播放器仍在播放")
            }
        }
    }

    /**
     * 暂停时补发一次当前位置：阅读页重绘后仍要保留暂停位置的朗读高亮。
     */
    private fun emitPausedProgress(track: AudioTrack) {
        val playhead = runCatching { track.playbackHeadPosition.toLong() }.getOrDefault(-1L)
        progressTracker.locate(playhead)?.let { played ->
            nowSpeak = played.paragraphIndex
            paragraphStartPos = played.offsetInParagraph
            readAloudNumber = played.charPosition
            // 与系统 TTS 一致：高亮按整段发布，段内精确位置只用于恢复播放
            upTtsProgress(played.charStart)
        }
    }

    override fun resumeReadAloud() {
        super.resumeReadAloud()
        val track = audioTrack
        val writerActive = writerJob?.isActive == true
        if (track != null && (speakJob?.isActive == true || writerActive)) {
            runCatching { track.play() }.onFailure { play() }
        } else {
            play()
        }
    }

    override fun upSpeechRate(reset: Boolean) {
        if (isRun && !pause) {
            playStop()
            play()
        }
    }

    /** 引擎固定 1 倍合成：Matcha/Melo 在 length_scale != 1 时会吞字。 */
    private fun synthesisSpeed(): Float = SYNTHESIS_SPEED

    private fun playbackSpeed(): Float = localTtsPlaybackSpeed(AppConfig.speechRatePlay)

    /** 变速放在播放层（Sonic 时间伸缩，变速不变调）；失败则按 1 倍播放。 */
    private fun applyPlaybackSpeed(track: AudioTrack) {
        val speed = playbackSpeed()
        if (speed == 1f) return
        runCatching {
            track.playbackParams = PlaybackParams().setSpeed(speed).setPitch(1f)
        }.onFailure {
            
            AppLog.putDebug("本地 TTS 变速失败, 按原速播放: ${it.localizedMessage}")
        }
    }

    private fun createAudioTrack(sampleRate: Int): AudioTrack {
        val minBuffer = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_FLOAT
        )
        // 缓冲至少覆盖预缓冲时段，合成端短暂停顿时用缓冲垫过去。
        val prebufferBytes = sampleRate * TRACK_BUFFER_SECONDS * 4
        val bufferSize = if (minBuffer > 0) {
            maxOf(minBuffer * 4, prebufferBytes)
        } else {
            prebufferBytes
        }
        val attributes = AudioAttributes.Builder()
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .build()
        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .setSampleRate(sampleRate)
            .build()
        return AudioTrack(
            attributes,
            format,
            bufferSize,
            AudioTrack.MODE_STREAM,
            AudioManager.AUDIO_SESSION_ID_GENERATE
        )
    }

    private fun releaseAudioTrack() {
        audioTrack?.let { track ->
            runCatching {
                track.pause()
                track.flush()
                track.stop()
                track.release()
            }
        }
        audioTrack = null
    }

    private fun isCurrent(sessionId: Long): Boolean {
        return playbackSessionId.get() == sessionId
    }

    private companion object {
        const val PROGRESS_INTERVAL_MS = 200L
        const val DRAIN_POLL_MS = 60L

        /** 合成最多领先播放 30 秒，防止长时间暂停时无限占用内存。 */
        const val MAX_BUFFERED_SECONDS = 30L

        /** AudioTrack 缓冲留 3 秒，覆盖 1.5 秒预缓冲与句间抖动。 */
        const val TRACK_BUFFER_SECONDS = 3

        const val QUEUE_OFFER_WAIT_MS = 50L
        const val WRITER_IDLE_POLL_MS = 30L
        const val WRITER_PREBUFFER_POLL_MS = 20L
        const val WRITER_WRITE_WAIT_MS = 5L

        /** 合成固定 1 倍，倍速只作用于播放层。 */
        const val SYNTHESIS_SPEED = 1f
    }

    override fun onDestroy() {
        destroyed = true
        playStop()
        ttsInitJob?.cancel()
        val engine = tts
        tts = null
        ttsReady = false
        if (engine != null) {
            // 等生成线程看到 stopRequested 后退出，避免在 native 生成中途释放模型
            Thread {
                runCatching {
                    Thread.sleep(300L)
                    engine.release()
                }
            }.apply {
                isDaemon = true
                start()
            }
        }
        super.onDestroy()
    }

    override fun aloudServicePendingIntent(actionStr: String): PendingIntent? {
        return servicePendingIntent<NeuralTtsReadAloudService>(actionStr)
    }

    /**
     * sherpa-onnx 通过 JNI 按签名 ([F)Ljava/lang/Integer; 查找 invoke，
     * Kotlin 2.x 的 indy lambda 不生成该签名，必须用显式类。
     */
    class FloatCallback(
        private val block: (FloatArray) -> Int,
    ) : (FloatArray) -> Int {
        override fun invoke(p1: FloatArray): Int = block(p1)
    }
}
