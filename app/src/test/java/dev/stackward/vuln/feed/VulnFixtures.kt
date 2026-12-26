package dev.stackward.vuln.feed

import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream

internal fun vulnText(name: String): String = vulnBytes(name).toString(Charsets.UTF_8)

internal fun vulnBytes(name: String): ByteArray {
    val loader = checkNotNull(Thread.currentThread().contextClassLoader) { "no class loader" }
    val stream = checkNotNull(loader.getResourceAsStream("vuln/$name")) {
        "missing fixture vuln/$name"
    }
    return stream.use { it.readBytes() }
}

internal fun gzip(bytes: ByteArray): ByteArray {
    val out = ByteArrayOutputStream()
    GZIPOutputStream(out).use { gzip -> gzip.write(bytes) }
    return out.toByteArray()
}
