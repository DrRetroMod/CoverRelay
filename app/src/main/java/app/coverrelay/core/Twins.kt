package app.coverrelay.core

import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * Tells whether two files are the same picture. A converted image shares no bytes with the one it came from, so each
 * conversion is remembered in [saved]. Otherwise it would look like different art, and be offered again every time.
 */
class Twins(private val saved: File? = null) {
    private val pairs: MutableSet<Set<String>> by lazy {
        ConcurrentHashMap.newKeySet<Set<String>>().apply {
            runCatching { saved?.takeIf { it.isFile }?.forEachLine { add(it.split(' ').toSet()) } }
        }
    }
    private val sizes: MutableSet<Set<Long>> by lazy {
        ConcurrentHashMap.newKeySet<Set<Long>>().apply { pairs.forEach { add(it.sizes()) } }
    }

    private fun Set<String>.sizes() = mapNotNull { it.substringBefore('-').toLongOrNull() }.toSet()

    fun same(a: File, b: File): Boolean = runCatching {
        val (x, y) = a.length() to b.length()
        if (x != y && setOf(x, y) !in sizes) return false
        val (printA, printB) = print(a) to print(b)
        printA == printB || setOf(printA, printB) in pairs
    }.getOrDefault(false)

    fun remember(a: File, b: File) {
        val pair = setOf(print(a), print(b))
        if (pair.size == 2 && pairs.add(pair)) {
            sizes.add(pair.sizes())
            runCatching { saved?.appendText(pair.joinToString(" ", postfix = "\n")) }
        }
    }

    /** Size, then the first and last 64 KB. Compressed images that differ will differ there. */
    private fun print(f: File): String = RandomAccessFile(f, "r").use { r ->
        val part = minOf(64 * 1024L, r.length()).toInt()
        val digest = MessageDigest.getInstance("MD5")
        val bytes = ByteArray(part)
        r.readFully(bytes)
        digest.update(bytes)
        r.seek(r.length() - part)
        r.readFully(bytes)
        digest.update(bytes)
        "${r.length()}-" + digest.digest().joinToString("") { "%02x".format(it) }
    }
}

/** png, jpg or webp, going by what's in the file. Its name can be wrong. */
fun File.imageType(): String? {
    val start = ByteArray(12)
    val read = inputStream().use { it.read(start) }
    val text = String(start, Charsets.ISO_8859_1)
    return when {
        read < 12 -> null
        text.startsWith("\u0089PNG") -> "png"
        text.startsWith("ÿØ") -> "jpg"
        text.startsWith("RIFF") && text.endsWith("WEBP") -> "webp"
        else -> null
    }
}
