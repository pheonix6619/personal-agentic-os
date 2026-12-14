package com.agenticos.app.data.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max
import kotlin.math.roundToInt

data class CompressedUploadImage(
    val filename: String,
    val bytes: ByteArray,
)

@Singleton
class ImageCompressor @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    suspend fun compressForNim(uri: Uri, targetMaxBytes: Int = 160 * 1024): CompressedUploadImage =
        withContext(Dispatchers.IO) {
            val filename = resolveFilename(uri)
            val mimeType = context.contentResolver.getType(uri).orEmpty().lowercase()
            if (mimeType == "application/pdf" || filename.endsWith(".pdf", ignoreCase = true)) {
                val pdfBytes = context.contentResolver.openInputStream(uri)?.use { stream ->
                    stream.readBytes()
                } ?: error("Unable to read selected PDF")
                require(pdfBytes.isNotEmpty()) { "Selected PDF is empty" }
                require(pdfBytes.size <= 18 * 1024 * 1024) { "PDF exceeds 18 MB limit" }
                val pdfName = if (filename.endsWith(".pdf", ignoreCase = true)) filename else "$filename.pdf"
                return@withContext CompressedUploadImage(pdfName, pdfBytes)
            }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, bounds)
            }

            val maxDim = 1440
            val srcMax = max(bounds.outWidth, bounds.outHeight).coerceAtLeast(1)
            var sampleSize = 1
            while (srcMax / sampleSize > maxDim * 2) {
                sampleSize *= 2
            }

            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val decoded = context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOpts)
            } ?: error("Unable to read selected image")

            val scaled = if (max(decoded.width, decoded.height) > maxDim) {
                val ratio = maxDim.toFloat() / max(decoded.width, decoded.height).toFloat()
                val targetW = (decoded.width * ratio).roundToInt().coerceAtLeast(1)
                val targetH = (decoded.height * ratio).roundToInt().coerceAtLeast(1)
                Bitmap.createScaledBitmap(decoded, targetW, targetH, true).also {
                    if (it !== decoded) decoded.recycle()
                }
            } else {
                decoded
            }

            try {
                var quality = 86
                var output = ByteArray(0)
                while (quality >= 42) {
                    val buffer = ByteArrayOutputStream()
                    scaled.compress(Bitmap.CompressFormat.JPEG, quality, buffer)
                    output = buffer.toByteArray()
                    if (output.size <= targetMaxBytes) break
                    quality -= 10
                }
                val cleanName = filename.substringBeforeLast('.') + ".jpg"
                CompressedUploadImage(cleanName, output)
            } finally {
                scaled.recycle()
            }
        }

    private fun resolveFilename(uri: Uri): String {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) {
                        val candidate = cursor.getString(idx)
                        if (!candidate.isNullOrBlank()) return candidate
                    }
                }
            }
        return "capture_${System.currentTimeMillis()}.jpg"
    }
}
