package io.legado.app.model

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadAloudEngineSwitchTest {

    @Test
    fun `playing same book restarts after engine switch`() {
        assertTrue(
            shouldRestartReadAloudAfterEngineSwitch(
                playing = true,
                readAloudBookUrl = "book://a",
                visibleBookUrl = "book://a",
            )
        )
    }

    @Test
    fun `paused stays stopped`() {
        assertFalse(
            shouldRestartReadAloudAfterEngineSwitch(
                playing = false,
                readAloudBookUrl = "book://a",
                visibleBookUrl = "book://a",
            )
        )
    }

    @Test
    fun `listening to another book does not hijack visible book`() {
        assertFalse(
            shouldRestartReadAloudAfterEngineSwitch(
                playing = true,
                readAloudBookUrl = "book://a",
                visibleBookUrl = "book://b",
            )
        )
    }

    @Test
    fun `missing session does not restart`() {
        assertFalse(
            shouldRestartReadAloudAfterEngineSwitch(
                playing = true,
                readAloudBookUrl = null,
                visibleBookUrl = "book://a",
            )
        )
    }
}
