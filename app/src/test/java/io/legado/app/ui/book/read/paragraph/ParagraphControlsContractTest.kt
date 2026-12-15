package io.legado.app.ui.book.read.paragraph

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ParagraphControlsContractTest {

    @Test
    fun `paragraph view exposes controls and progress`() {
        val view = read("java/io/legado/app/ui/book/read/paragraph/ParagraphReadView.kt")
        assertTrue(view.contains("onPreviousChapter"))
        assertTrue(view.contains("onNextChapter"))
        assertTrue(view.contains("onPlayPause"))
        assertTrue(view.contains("fun updateControls()"))
        assertTrue(view.contains("ParagraphPosition.readProgress"))
        assertTrue(view.contains("AppConfig.paragraphReadControls"))
        assertTrue(view.contains("AppConfig.paragraphReadProgress"))
    }

    @Test
    fun `activity wires paragraph controls`() {
        val activity = read("java/io/legado/app/ui/book/read/ReadBookActivity.kt")
        assertTrue(activity.contains("onPreviousChapter = {"))
        assertTrue(activity.contains("onNextChapter = {"))
        assertTrue(activity.contains("onPlayPause = { playParagraph() }"))
        assertTrue(activity.contains("paragraphReadView.updateControls()"))
    }

    @Test
    fun `controls and progress have settings and strings`() {
        val prefer = read("java/io/legado/app/constant/PreferKey.kt")
        assertTrue(prefer.contains("paragraphReadControls"))
        assertTrue(prefer.contains("paragraphReadProgress"))
        val config = read("java/io/legado/app/help/config/AppConfig.kt")
        assertTrue(config.contains("val paragraphReadControls"))
        assertTrue(config.contains("val paragraphReadProgress"))
        assertTrue(read("res/xml/pref_config_read.xml").contains("paragraphReadControls"))
        assertTrue(read("res/xml/pref_config_read.xml").contains("paragraphReadProgress"))
        assertTrue(read("res/values/strings.xml").contains("name=\"paragraph_play\""))
        assertTrue(read("res/values-zh/strings.xml").contains("name=\"paragraph_play\""))
    }

    private fun read(path: String): String {
        val candidates = listOf(
            File("src/main/$path"),
            File("app/src/main/$path"),
        )
        return candidates.firstOrNull { it.isFile }?.readText()
            ?: error("Missing project file: $path")
    }
}
