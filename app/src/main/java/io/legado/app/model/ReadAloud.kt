package io.legado.app.model

import android.content.Context
import android.content.Intent
import android.os.Bundle
import io.legado.app.R
import io.legado.app.constant.AppLog
import io.legado.app.constant.EventBus
import io.legado.app.constant.IntentAction
import io.legado.app.data.entities.Book
import io.legado.app.help.config.AppConfig
import io.legado.app.help.tts.RemoteTtsEngines
import io.legado.app.help.tts.parseTtsSelection
import io.legado.app.service.BaseReadAloudService
import io.legado.app.service.NeuralTtsReadAloudService
import io.legado.app.service.TTSReadAloudService
import io.legado.app.utils.LogUtils
import io.legado.app.utils.postEvent
import io.legado.app.utils.startForegroundServiceCompat
import io.legado.app.utils.toastOnUi
import splitties.init.appCtx

data class ParagraphTtsStart(
    val bookUrl: String,
    val chapterIndex: Int,
    val itemId: String,
    val chapterPosition: Int
)

data class ParagraphTtsStopped(
    val bookUrl: String,
    val chapterIndex: Int,
    val readerSession: Long
)

internal fun resolveReadAloudEngineName(
    ttsEngine: String?,
    systemTtsName: String,
): String {
    val engine = ttsEngine?.takeIf { it.isNotBlank() } ?: return systemTtsName
    return parseTtsSelection(engine)?.title?.takeIf { it.isNotBlank() } ?: systemTtsName
}

/** 切换引擎只在“正在播放同一本书”时自动续播; 暂停态仍保持停止。 */
internal fun shouldRestartReadAloudAfterEngineSwitch(
    playing: Boolean,
    readAloudBookUrl: String?,
    visibleBookUrl: String?,
): Boolean = playing && readAloudBookUrl != null && readAloudBookUrl == visibleBookUrl

object ReadAloud {
    const val ACTION_PARAGRAPH_PLAY = "paragraphPlay"
    const val ACTION_PARAGRAPH_CHAPTER = "paragraphChapter"
    const val EXTRA_RETURN_TO_POSITION = "readAloudReturnToPosition"

    val ttsEngine get() = AppConfig.ttsEngine

    /** 正在朗读的会话书；与当前阅读书可能不同 */
    val readAloudBook: Book?
        get() = ReadAloudSession.book

    val readAloudBookUrl: String?
        get() = ReadAloudSession.bookUrl

    fun isReadingBook(bookUrl: String?): Boolean = ReadAloudSession.isReadingBook(bookUrl)

    val isNeuralTtsSelected: Boolean
        get() = parseTtsSelection(ttsEngine)?.let {
            RemoteTtsEngines.isLocalCode(it.code)
        } == true
    private var aloudClass: Class<*> = getReadAloudClass()

    private fun targetServiceClass(): Class<*> =
        BaseReadAloudService.currentServiceClass ?: aloudClass

    val followReadAloudPosition: Boolean
        get() = BaseReadAloudService.followReadAloudPosition

    /** 用户手动脱离朗读跟随后, 进度事件不能自动恢复跟随。 */
    val isFollowManuallyDetached: Boolean
        get() = BaseReadAloudService.isFollowManuallyDetached

    val readAloudChapterIndex: Int
        get() = BaseReadAloudService.readAloudChapterIndex

    val readAloudChapterStart: Int
        get() = BaseReadAloudService.readAloudChapterStart

    fun detachReadAloudFollow() {
        BaseReadAloudService.detachReadAloudFollow()
    }

    fun restoreReadAloudFollow() {
        BaseReadAloudService.restoreReadAloudFollow()
    }

    private fun getReadAloudClass(): Class<*> {
        val ttsEngine = ttsEngine
        if (ttsEngine.isNullOrBlank()) {
            return TTSReadAloudService::class.java
        }
        val engineValue = parseTtsSelection(ttsEngine)?.code
        if (engineValue != null && RemoteTtsEngines.isLocalCode(engineValue)) {
            return NeuralTtsReadAloudService::class.java
        }
        return TTSReadAloudService::class.java
    }

    fun upReadAloudClass(restartIfPlaying: Boolean = false) {
        val restart = restartIfPlaying && shouldRestartReadAloudAfterEngineSwitch(
            playing = BaseReadAloudService.isPlay(),
            readAloudBookUrl = readAloudBookUrl,
            visibleBookUrl = ReadBook.book?.bookUrl,
        )
        stop(appCtx)
        aloudClass = getReadAloudClass()
        if (restart) {
            // 切换引擎前正在播放: 换类后从当前可见位置继续, 不要停成暂停态。
            play(appCtx, play = true)
        }
    }

    fun play(
        context: Context,
        play: Boolean = true,
        pageIndex: Int = ReadBook.durPageIndex,
        startPos: Int = 0,
        rewindToSentenceStart: Boolean = false
    ) {
        if (!BaseReadAloudService.isRun) {
            restoreReadAloudFollow()
        }
        val token = BaseReadAloudService.beginPositionChange()
        val intent = Intent(context, targetServiceClass())
        intent.putExtra("positionToken", token)
        intent.action = IntentAction.play
        intent.putExtra("bookUrl", ReadBook.book?.bookUrl)
        intent.putExtra("play", play)
        intent.putExtra("pageIndex", pageIndex)
        intent.putExtra("startPos", startPos)
        intent.putExtra("rewindToSentenceStart", rewindToSentenceStart)
        LogUtils.d("ReadAloud", intent.toString())
        try {
            context.startForegroundServiceCompat(intent)
        } catch (e: Exception) {
            BaseReadAloudService.finishPositionChange(token)
            val msg = "启动朗读服务出错\n${e.localizedMessage}"
            AppLog.put(msg, e)
            context.toastOnUi(msg)
        }
    }

    fun playByEventBus(
        play: Boolean = true,
        pageIndex: Int = ReadBook.durPageIndex,
        startPos: Int = 0
    ) {
        val bundle = Bundle().apply {
            putString("bookUrl", ReadBook.book?.bookUrl)
            putBoolean("play", play)
            putInt("pageIndex", pageIndex)
            putInt("startPos", startPos)
        }
        postEvent(EventBus.READ_ALOUD_PLAY, bundle)
    }

    fun playParagraph(
        context: Context,
        position: Int,
        itemId: String? = null,
        play: Boolean = true,
        preservePlaybackState: Boolean = false,
    ) {
        if (!BaseReadAloudService.isRun) restoreReadAloudFollow()
        val intent = Intent(context, targetServiceClass()).apply {
            action = ACTION_PARAGRAPH_PLAY
            putExtra("position", position)
            putExtra("itemId", itemId)
            putExtra("play", play)
            putExtra("preservePlaybackState", preservePlaybackState)
            putExtra("paragraphBookUrl", ReadBook.book?.bookUrl)
            putExtra("paragraphChapterUrl", ReadBook.curTextChapter?.chapter?.url)
        }
        try {
            context.startForegroundServiceCompat(intent)
        } catch (e: Exception) {
            val msg = "启动朗读服务出错\n${e.localizedMessage}"
            AppLog.put(msg, e)
            context.toastOnUi(msg)
        }
    }

    fun changeParagraphChapter(context: Context, next: Boolean) {
        if (BaseReadAloudService.isRun && followReadAloudPosition) {
            context.startForegroundServiceCompat(Intent(context, targetServiceClass()).apply {
                action = ACTION_PARAGRAPH_CHAPTER
                putExtra("next", next)
            })
        } else if (next) {
            ReadBook.moveToNextChapter(true)
        } else {
            ReadBook.moveToPrevChapter(true, toLast = false)
        }
    }

    fun cancelParagraphChapterPlayback() {
        BaseReadAloudService.cancelParagraphChapterPlayback()
    }

    fun pause(context: Context) {
        if (BaseReadAloudService.isRun) {
            val intent = Intent(context, targetServiceClass())
            intent.action = IntentAction.pause
            context.startForegroundServiceCompat(intent)
        }
    }

    fun resume(context: Context) {
        if (BaseReadAloudService.isRun) {
            val intent = Intent(context, targetServiceClass())
            intent.action = IntentAction.resume
            context.startForegroundServiceCompat(intent)
        }
    }

    fun stop(context: Context) {
        if (BaseReadAloudService.isRun) {
            val intent = Intent(context, targetServiceClass())
            intent.action = IntentAction.stop
            context.startForegroundServiceCompat(intent)
        }
    }

    fun prevParagraph(context: Context) {
        if (BaseReadAloudService.isRun) {
            val intent = Intent(context, targetServiceClass())
            intent.action = IntentAction.prevParagraph
            context.startForegroundServiceCompat(intent)
        }
    }

    fun nextParagraph(context: Context) {
        if (BaseReadAloudService.isRun) {
            val intent = Intent(context, targetServiceClass())
            intent.action = IntentAction.nextParagraph
            context.startForegroundServiceCompat(intent)
        }
    }

    fun prevChapter(context: Context) {
        if (BaseReadAloudService.isRun) {
            val intent = Intent(context, targetServiceClass())
            intent.action = IntentAction.prev
            context.startForegroundServiceCompat(intent)
        }
    }

    fun nextChapter(context: Context) {
        if (BaseReadAloudService.isRun) {
            val intent = Intent(context, targetServiceClass())
            intent.action = IntentAction.next
            context.startForegroundServiceCompat(intent)
        }
    }

    fun upTtsSpeechRate(context: Context) {
        if (BaseReadAloudService.isRun) {
            val intent = Intent(context, targetServiceClass())
            intent.action = IntentAction.upTtsSpeechRate
            context.startForegroundServiceCompat(intent)
        }
    }

    fun setTimer(context: Context, minute: Int) {
        if (BaseReadAloudService.isRun) {
            val intent = Intent(context, targetServiceClass())
            intent.action = IntentAction.setTimer
            intent.putExtra("minute", minute)
            context.startForegroundServiceCompat(intent)
        }
    }

    fun setChapterStop(context: Context, count: Int) {
        if (BaseReadAloudService.isRun) {
            val intent = Intent(context, targetServiceClass())
            intent.action = IntentAction.setChapterStop
            intent.putExtra("count", count)
            context.startForegroundServiceCompat(intent)
        }
    }

    fun getEngineName(context: Context): String {
        val systemTtsName = context.getString(R.string.system_tts)
        return resolveReadAloudEngineName(ttsEngine, systemTtsName)
    }

}
