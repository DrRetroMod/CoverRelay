package app.coverrelay

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import app.coverrelay.core.imageType
import java.io.File
import java.io.IOException

/**
 * Saves [source] to [target] as a png, jpg or webp. A jpg can't be see-through, so an image that is stays a PNG inside.
 * Front ends go by what's in the file once they've found it, and Cocoon saves its own .jpg logos that way.
 */
fun convertImage(source: File, target: File, type: String) {
    val bitmap = try {
        BitmapFactory.decodeFile(source.path)
    } catch (e: OutOfMemoryError) {
        throw IOException("It's too big to convert")
    } ?: throw IOException("It couldn't be read as an image")
    try {
        val format = when {
            type == "webp" -> Bitmap.CompressFormat.WEBP_LOSSLESS
            type == "png" || bitmap.seeThrough() -> Bitmap.CompressFormat.PNG
            else -> Bitmap.CompressFormat.JPEG
        }
        if (format == Bitmap.CompressFormat.PNG && source.imageType() == "png") {
            source.copyTo(target, overwrite = true)
        } else if (!target.outputStream().use { bitmap.compress(format, 95, it) }) {
            throw IOException("It couldn't be converted")
        }
    } finally {
        bitmap.recycle()
    }
}

private fun Bitmap.seeThrough(): Boolean {
    if (!hasAlpha()) return false
    val row = IntArray(width)
    return (0 until height).any { y ->
        getPixels(row, 0, width, 0, y, width, 1)
        row.any { it ushr 24 < 255 }
    }
}
