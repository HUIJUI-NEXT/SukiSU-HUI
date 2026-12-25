package com.hui.agent.core.storage

import java.io.InputStream
import java.io.OutputStream

/**
 * Copies an attachment while enforcing both the per-file and aggregate byte budgets.
 *
 * The caller owns cleanup of the destination file when this throws.  The limiter never
 * relies on InputStream.available(), because providers backed by SAF often report zero.
 * It requests at most one byte beyond the remaining budget, so an oversized stream is
 * rejected before any over-limit bytes are written.
 */
object AttachmentStreamLimiter {
    class LimitExceededException(message: String) : IllegalArgumentException(message)

    fun copy(
        input: InputStream,
        output: OutputStream,
        existingTotalBytes: Long,
        singleLimitBytes: Long,
        totalLimitBytes: Long,
        bufferSize: Int = 8192,
    ): Long {
        require(existingTotalBytes >= 0L) { "existingTotalBytes must be non-negative" }
        require(singleLimitBytes >= 0L) { "singleLimitBytes must be non-negative" }
        require(totalLimitBytes >= 0L) { "totalLimitBytes must be non-negative" }
        require(bufferSize > 0) { "bufferSize must be positive" }
        val totalRemaining = totalLimitBytes - existingTotalBytes
        if (totalRemaining < 0L) {
            throw LimitExceededException("attachment total budget already exceeded")
        }

        val buffer = ByteArray(bufferSize)
        var copied = 0L
        while (true) {
            val remaining = minOf(singleLimitBytes - copied, totalRemaining - copied)
            if (remaining < 0L) {
                throw LimitExceededException("attachment byte budget exceeded")
            }
            // Reading one byte beyond the remaining budget lets us reject a stream without
            // writing that over-limit byte.  The cast is safe after the non-negative check.
            val requested = minOf(buffer.size.toLong(), remaining + 1L).toInt()
            val count = input.read(buffer, 0, requested)
            if (count < 0) break
            if (count.toLong() > remaining) {
                throw LimitExceededException("attachment byte budget exceeded")
            }
            if (count == 0) continue
            output.write(buffer, 0, count)
            copied += count.toLong()
        }
        return copied
    }
}
