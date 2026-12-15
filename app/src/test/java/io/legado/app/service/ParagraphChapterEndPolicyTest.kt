package io.legado.app.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ParagraphChapterEndPolicyTest {

    private fun canAdvance(
        paragraphMode: Boolean = true,
        isRun: Boolean = true,
        paused: Boolean = false,
        currentPlayback: Boolean = true,
        sameChapter: Boolean = true,
        chapterLoadPending: Boolean = false,
        nowSpeak: Int = 5,
        lastParagraph: Int = 5,
        engineSpeaking: Boolean = false,
        idleMs: Long = 12_000L,
        graceMs: Long = 12_000L,
    ): Boolean = shouldAdvanceParagraphChapterAtEnd(
        paragraphMode, isRun, paused, currentPlayback, sameChapter,
        chapterLoadPending, nowSpeak, lastParagraph, engineSpeaking, idleMs, graceMs,
    )

    @Test
    fun `advances only after last paragraph is idle and engine finished`() {
        assertTrue(canAdvance())
        assertTrue(canAdvance(idleMs = 20_000L))
    }

    @Test
    fun `never advances while still speaking or far before the last paragraph`() {
        assertFalse(canAdvance(engineSpeaking = true))
        assertFalse(canAdvance(nowSpeak = 3, lastParagraph = 5))
        assertFalse(canAdvance(nowSpeak = 0, lastParagraph = 1))
        assertFalse(canAdvance(idleMs = 11_999L))
    }

    @Test
    fun `tolerates one missed last-paragraph callback`() {
        assertTrue(canAdvance(nowSpeak = 4, lastParagraph = 5))
    }

    @Test
    fun `never advances in the middle of a chapter no matter how long it idles`() {
        assertFalse(canAdvance(nowSpeak = 10, lastParagraph = 70, idleMs = 600_000L))
        assertFalse(canAdvance(nowSpeak = 2, lastParagraph = 70, idleMs = Long.MAX_VALUE / 2))
    }

    @Test
    fun `system tts init failure pauses instead of staying silent`() {
        val source = projectFile(
            "src/main/java/io/legado/app/service/TTSReadAloudService.kt"
        ).readText()
        val init = source.substringAfter("private fun onTtsInitialized")
            .substringBefore("override fun play")
        assertTrue(init.contains("pauseReadAloud()"))
        assertFalse(init.contains("if (AppConfig.paragraphReadMode) pauseReadAloud()"))
    }

    @Test
    fun `chapter watchdog survives transient chapter loading`() {
        val source = projectFile(
            "src/main/java/io/legado/app/service/TTSReadAloudService.kt"
        ).readText()
        val watchdog = source.substringAfter("private fun armChapterEndWatchdog")
            .substringBefore("private fun playParagraphQueue")
        assertTrue(watchdog.contains("if (!chapterLoadPending)"))
        assertTrue(watchdog.contains("isLastQueuedParagraphReached(nowSpeak, lastParagraph)"))
        assertFalse(watchdog.contains("shouldForceAdvanceStalledTts"))
    }

    @Test
    fun `paused service must not keep queueing speech`() {
        val source = projectFile(
            "src/main/java/io/legado/app/service/TTSReadAloudService.kt"
        ).readText()
        val speak = source.substringAfter("private fun speakCurrent(")
            .substringBefore("private fun isCurrentPlayback(")
        assertTrue(speak.contains("if (pause)"))
        assertTrue(speak.contains("return null"))
    }

    @Test
    fun `speech progress prefetches the next chapter`() {
        val source = projectFile("src/main/java/io/legado/app/service/BaseReadAloudService.kt")
            .readText()
        assertTrue(source.contains("private fun prefetchNextSpeechChapter("))
        assertTrue(source.contains("prefetchNextSpeechChapter(nextTextChapter.chapter.index)"))
        assertTrue(source.contains("prefetchNextSpeechChapter(prepared.textChapter.chapter.index)"))
    }

    @Test
    fun `invalid chapter content is rejected instead of being read`() {
        assertTrue(isInvalidSpeechContent("获取正文失败\ncache task stopped"))
        assertTrue(isInvalidSpeechContent("加载正文失败\n没有书源"))
        assertTrue(isInvalidSpeechContent("获取正文失败\ncache task stopped"))
        assertTrue(isInvalidSpeechContent("　　第一段。\n　　第二段。\n　　第三段。"))
        assertFalse(isInvalidSpeechContent("　　这是一段正常长度的章节正文。".repeat(6)))
    }

    @Test
    fun `chapter load failure streak pauses after three chapters`() {
        val source = projectFile("src/main/java/io/legado/app/service/BaseReadAloudService.kt")
            .readText()
        assertTrue(source.contains("MAX_CONSECUTIVE_SPEECH_CHAPTER_FAILURES = 3"))
        assertTrue(source.contains("speechChapterFailureStreak++"))
        assertTrue(source.contains("speechChapterFailureStreak = 0"))
        assertTrue(source.contains("正文获取失败，朗读已暂停"))
    }

    @Test
    fun `watchdog polls fast only near the chapter end`() {
        assertTrue(nearChapterEnd(nowSpeak = 8, lastParagraph = 10))
        assertTrue(nearChapterEnd(nowSpeak = 10, lastParagraph = 10))
        assertFalse(nearChapterEnd(nowSpeak = 7, lastParagraph = 10))
        assertFalse(nearChapterEnd(nowSpeak = 5, lastParagraph = 10))
    }

    @Test
    fun `stopping read aloud abandons audio focus and ignores stale callbacks`() {
        val source = projectFile("src/main/java/io/legado/app/service/BaseReadAloudService.kt")
            .readText()
        val destroy = source.substringAfter("override fun onDestroy()")
            .substringBefore("super.onDestroy()")
        assertTrue(destroy.contains("serviceDestroyed = true"))
        assertTrue(destroy.contains("abandonFocus()"))
        val focusHandler = source.substringAfter("override fun onAudioFocusChange(")
            .substringBefore("when (focusChange)")
        assertTrue(focusHandler.contains("serviceDestroyed"))
    }

    @Test
    fun `restarting read aloud marks the session active before the chapter is ready`() {
        val source = projectFile("src/main/java/io/legado/app/service/BaseReadAloudService.kt")
            .readText()
        val start = source.substringAfter("private fun newReadAloud(")
            .substringBefore("private fun loadSpeechChapterOnly(")
        assertTrue(start.contains("isRun = true"))
        assertTrue(start.contains("pause = false"))
    }

    @Test
    fun `chapter load completion cannot override a user pause`() {
        val source = projectFile("src/main/java/io/legado/app/service/BaseReadAloudService.kt")
            .readText()
        assertTrue(source.contains("if (!startPaused && !pause) play()"))
        assertFalse(source.contains("if (!startPaused) play()"))
    }

    @Test
    fun `unready chapter schedules a retry instead of silently stopping`() {
        val source = projectFile("src/main/java/io/legado/app/service/BaseReadAloudService.kt")
            .readText()
        assertEquals(
            2,
            Regex("scheduleChapterLoadRetry\\(index, 1\\)").findAll(source).count()
        )
    }

    @Test
    fun `chapter end watchdog is armed after the whole queue`() {
        val source = projectFile("src/main/java/io/legado/app/service/TTSReadAloudService.kt")
            .readText()
        assertTrue(source.contains("var lastQueuedIndex = -1"))
        assertTrue(source.contains("armChapterEndWatchdog(sessionId, lastQueuedIndex"))
    }

    @Test
    fun `paragraph queue arms the chapter end watchdog`() {
        val source = projectFile("src/main/java/io/legado/app/service/TTSReadAloudService.kt").readText()
        val queue = source
            .substringAfter("private fun playParagraphQueue")
            .substringBefore("private fun armParagraphChapterEndWatchdog")
        assertTrue(queue.contains("armParagraphChapterEndWatchdog("))
        assertTrue(queue.contains("queuedItems.lastIndex"))
    }

    @Test
    fun `never advances while paused or another chapter load is pending`() {
        assertFalse(canAdvance(paused = true))
        assertFalse(canAdvance(chapterLoadPending = true))
        assertFalse(canAdvance(currentPlayback = false))
        assertFalse(canAdvance(sameChapter = false))
        assertFalse(canAdvance(isRun = false))
        assertFalse(canAdvance(paragraphMode = false))
    }

    @Test
    fun `handoff recovery only runs while still waiting for the same switch`() {
        fun recover(
            isRun: Boolean = true,
            paused: Boolean = false,
            paragraphMode: Boolean = true,
            waiting: Boolean = true,
            current: Int = 9,
            expected: Int = 9,
        ) = shouldRecoverParagraphChapterHandoff(
            isRun, paused, paragraphMode, waiting, current, expected
        )

        assertTrue(recover())
        assertFalse(recover(waiting = false))
        assertFalse(recover(current = 10))
        assertFalse(recover(paused = true))
        assertFalse(recover(isRun = false))
        assertFalse(recover(paragraphMode = false))
    }

    @Test
    fun `chapter switch arms a service-side handoff fallback`() {
        val source = projectFile(
            "src/main/java/io/legado/app/service/BaseReadAloudService.kt"
        ).readText()
        val change = source.substringAfter("private fun changeParagraphChapter")
            .substringBefore("private fun armParagraphChapterHandoffWatchdog")
        assertTrue(change.contains("armParagraphChapterHandoffWatchdog(chapterIndex"))
        assertTrue(change.contains("if (moved)"))
    }

    private fun projectFile(pathInApp: String): File {
        return listOf(File(pathInApp), File("app/$pathInApp"))
            .firstOrNull { it.isFile }
            ?: error("Missing project file: $pathInApp")
    }
}
