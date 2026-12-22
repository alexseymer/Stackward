package dev.stackward.vuln.feed

import java.io.InputStream

/**
 * Counts bytes actually read from [delegate] and throws [FeedLimitException]
 * once that count passes [maxBytes]. Closing optionally closes [delegate].
 */
internal class LimitedInputStream(
    private val delegate: InputStream,
    private val maxBytes: Long,
    private val closeDelegate: Boolean = true,
    private val onClose: (() -> Unit)? = null,
) : InputStream() {

    var bytesRead: Long = 0L
        private set

    override fun read(): Int {
        val value = delegate.read()
        if (value >= 0) count(1)
        return value
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        val n = delegate.read(b, off, len)
        if (n > 0) count(n.toLong())
        return n
    }

    override fun skip(n: Long): Long {
        if (n <= 0L) return 0L
        val buf = ByteArray(minOf(n, 8192L).toInt())
        var skipped = 0L
        while (skipped < n) {
            val want = minOf(buf.size.toLong(), n - skipped).toInt()
            val read = read(buf, 0, want)
            if (read < 0) break
            skipped += read
        }
        return skipped
    }

    override fun available(): Int = delegate.available()

    override fun close() {
        try {
            if (closeDelegate) delegate.close()
        } finally {
            onClose?.invoke()
        }
    }

    private fun count(n: Long) {
        bytesRead += n
        if (bytesRead > maxBytes) {
            throw FeedLimitException("download exceeded $maxBytes bytes")
        }
    }
}

/** Counts bytes read from [delegate] without imposing its own cap. */
internal class CountingInputStream(
    private val delegate: InputStream,
    private val counter: LongArray,
) : InputStream() {

    override fun read(): Int {
        val value = delegate.read()
        if (value >= 0) counter[0]++
        return value
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        val n = delegate.read(b, off, len)
        if (n > 0) counter[0] += n.toLong()
        return n
    }

    override fun available(): Int = delegate.available()

    override fun close() {
        delegate.close()
    }
}

internal fun errorText(error: Throwable): String {
    val detail = error.message?.take(300)?.trim().orEmpty()
    return if (detail.isEmpty()) error.javaClass.simpleName else "${error.javaClass.simpleName}: $detail"
}

internal fun readStream(input: InputStream, maxBytes: Long): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buf = ByteArray(8192)
    var total = 0L
    while (true) {
        val n = input.read(buf)
        if (n < 0) break
        total += n
        if (total > maxBytes) throw FeedLimitException("body exceeded $maxBytes bytes")
        out.write(buf, 0, n)
    }
    return out.toByteArray()
}

/** Drain [input], counting uncompressed bytes, and abort when a cap is crossed. */
internal fun drainLimited(input: InputStream, maxEntryBytes: Long, totalSoFar: Long, maxTotalBytes: Long): Long {
    val buf = ByteArray(8192)
    var entryBytes = 0L
    while (true) {
        val n = input.read(buf)
        if (n < 0) return entryBytes
        if (entryBytes + n > maxEntryBytes) {
            throw FeedLimitException("zip entry exceeded $maxEntryBytes uncompressed bytes")
        }
        if (totalSoFar + entryBytes + n > maxTotalBytes) {
            throw FeedLimitException("zip exceeded $maxTotalBytes uncompressed bytes")
        }
        entryBytes += n
    }
}

internal fun readLimited(
    input: InputStream,
    maxEntryBytes: Long,
    totalSoFar: Long,
    maxTotalBytes: Long,
): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buf = ByteArray(8192)
    var entryBytes = 0L
    while (true) {
        val n = input.read(buf)
        if (n < 0) return out.toByteArray()
        if (entryBytes + n > maxEntryBytes) {
            throw FeedLimitException("zip entry exceeded $maxEntryBytes uncompressed bytes")
        }
        if (totalSoFar + entryBytes + n > maxTotalBytes) {
            throw FeedLimitException("zip exceeded $maxTotalBytes uncompressed bytes")
        }
        out.write(buf, 0, n)
        entryBytes += n
    }
}
