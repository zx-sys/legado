package io.legado.app.help.tts

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalTtsAudioQueueTest {

    private fun chunk(vararg values: Float) = values

    @Test
    fun takeReturnsChunksInFifoOrderAndTracksFrames() {
        val queue = LocalTtsAudioQueue(maxFrames = 100)
        assertTrue(queue.offer(chunk(1f, 2f), 0))
        assertTrue(queue.offer(chunk(3f), 0))
        assertEquals(3L, queue.bufferedFrames())

        assertArrayEquals(chunk(1f, 2f), queue.take(0), 0f)
        assertEquals(1L, queue.bufferedFrames())
        assertArrayEquals(chunk(3f), queue.take(0), 0f)
        assertEquals(0L, queue.bufferedFrames())
    }

    @Test
    fun offerWaitsAndFailsWhenQueueIsFull() {
        val queue = LocalTtsAudioQueue(maxFrames = 4)
        assertTrue(queue.offer(chunk(1f, 2f, 3f), 0))
        // 队列非空且再加会超限：最多等 30ms 后拒绝
        assertFalse(queue.offer(chunk(4f, 5f), 30))
        assertEquals(3L, queue.bufferedFrames())
    }

    @Test
    fun emptyQueueAcceptsOversizedChunkToKeepAudioIntact() {
        val queue = LocalTtsAudioQueue(maxFrames = 2)
        assertTrue(queue.offer(chunk(1f, 2f, 3f), 0))
        assertEquals(3L, queue.bufferedFrames())
    }

    @Test
    fun takeTimesOutWhenNoData() {
        val queue = LocalTtsAudioQueue(maxFrames = 10)
        val start = System.currentTimeMillis()
        assertNull(queue.take(40))
        assertTrue(System.currentTimeMillis() - start >= 30)
    }

    @Test
    fun blockedOfferWakesUpWhenConsumerTakesData() {
        val queue = LocalTtsAudioQueue(maxFrames = 2)
        assertTrue(queue.offer(chunk(1f, 2f), 0))
        val offerThread = Thread {
            assertTrue(queue.offer(chunk(3f, 4f), 2_000))
        }
        offerThread.start()
        Thread.sleep(50)
        assertTrue(offerThread.isAlive)
        assertArrayEquals(chunk(1f, 2f), queue.take(100), 0f)
        offerThread.join(2_000)
        assertFalse(offerThread.isAlive)
        assertEquals(2L, queue.bufferedFrames())
    }

    @Test
    fun takeDrainsRemainingDataAfterCloseThenReturnsNull() {
        val queue = LocalTtsAudioQueue(maxFrames = 10)
        assertTrue(queue.offer(chunk(1f), 0))
        assertTrue(queue.offer(chunk(2f), 0))
        queue.close()

        assertArrayEquals(chunk(1f), queue.take(0), 0f)
        assertArrayEquals(chunk(2f), queue.take(0), 0f)
        assertNull(queue.take(0))
    }

    @Test
    fun clearDropsPendingAudio() {
        val queue = LocalTtsAudioQueue(maxFrames = 10)
        assertTrue(queue.offer(chunk(1f, 2f), 0))
        queue.clear()
        assertEquals(0L, queue.bufferedFrames())
        assertNull(queue.take(0))
    }
}
