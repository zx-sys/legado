package io.legado.app.help.tts

import java.util.ArrayDeque
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock

/**
 * 合成线程与播放线程之间的有界音频队列，按帧数限流。
 *
 * 合成速度跟不上播放时，旧实现直接在合成回调里写 AudioTrack，缓冲一空就被系统移除音轨并丢弃音频；
 * 现在由写线程从队列取数，队列见底可主动暂停音轨等待补数。
 */
class LocalTtsAudioQueue(private val maxFrames: Long) {

    private val lock = ReentrantLock()
    private val notEmpty = lock.newCondition()
    private val notFull = lock.newCondition()
    private val chunks = ArrayDeque<FloatArray>()
    private var frames = 0L
    private var closed = false

    /**
     * 入队一段合成音频；队列满时最多等待 [timeoutMs]。
     * 空队列允许接收超过上限的单段（一段音频本身就可能很长）。
     */
    fun offer(samples: FloatArray, timeoutMs: Long): Boolean {
        if (samples.isEmpty()) return true
        val size = samples.size.toLong()
        var remaining = TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        lock.lock()
        try {
            while (!closed && frames > 0 && frames + size > maxFrames) {
                if (remaining <= 0) return false
                remaining = notFull.awaitNanos(remaining)
            }
            if (closed) return false
            chunks.addLast(samples)
            frames += size
            notEmpty.signalAll()
            return true
        } finally {
            lock.unlock()
        }
    }

    /** 取一段音频；无数据时最多等待 [timeoutMs]，超时返回 null。 */
    fun take(timeoutMs: Long): FloatArray? {
        var remaining = TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        lock.lock()
        try {
            while (chunks.isEmpty() && !closed) {
                if (remaining <= 0) return null
                remaining = notEmpty.awaitNanos(remaining)
            }
            val chunk = chunks.pollFirst() ?: return null
            frames -= chunk.size
            notFull.signalAll()
            return chunk
        } finally {
            lock.unlock()
        }
    }

    fun bufferedFrames(): Long {
        lock.lock()
        try {
            return frames
        } finally {
            lock.unlock()
        }
    }

    /** 合成结束：不再接收新数据，已入队数据仍可继续取走。 */
    fun close() {
        lock.lock()
        try {
            closed = true
            notEmpty.signalAll()
            notFull.signalAll()
        } finally {
            lock.unlock()
        }
    }

    fun clear() {
        lock.lock()
        try {
            chunks.clear()
            frames = 0
            notFull.signalAll()
        } finally {
            lock.unlock()
        }
    }
}
