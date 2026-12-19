package com.agenticos.app.data.media

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DeviceFileSaver @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    suspend fun saveToDownloads(
        filename: String,
        mimeType: String,
        bytes: ByteArray,
    ): Uri = withContext(Dispatchers.IO) {
        val safeName = filename.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "download.bin" }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, safeName)
                put(MediaStore.Downloads.MIME_TYPE, mimeType)
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/AgenticOS")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: error("Failed to create MediaStore download entry")
            resolver.openOutputStream(uri)?.use { it.write(bytes) }
                ?: error("Failed to write download bytes")
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            uri
        } else {
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "AgenticOS"
            ).apply { mkdirs() }
            val dest = File(dir, safeName)
            dest.writeBytes(bytes)
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", dest)
        }
    }

    suspend fun writeTempShareFile(filename: String, bytes: ByteArray): File =
        withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, "shared_exports").apply { mkdirs() }
            val safeName = filename.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "export.bin" }
            val file = File(dir, safeName)
            file.writeBytes(bytes)
            file
        }

    fun otaUpdateDestination(versionName: String): File {
        val dir = File(context.cacheDir, "ota_updates").apply { mkdirs() }
        val safeVer = versionName.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "latest" }
        return File(dir, "PersonalAgenticOS-$safeVer.apk")
    }

    suspend fun writeVerifiedOtaApk(versionName: String, expectedSha256: String, bytes: ByteArray): File =
        withContext(Dispatchers.IO) {
            require(bytes.isNotEmpty()) { "Downloaded APK is empty" }
            val digest = java.security.MessageDigest.getInstance("SHA-256")
                .digest(bytes)
                .joinToString("") { "%02x".format(it) }
            if (expectedSha256.isNotBlank()) {
                require(digest.equals(expectedSha256.trim(), ignoreCase = true)) {
                    "APK SHA-256 verification failed"
                }
            }
            val file = otaUpdateDestination(versionName)
            file.writeBytes(bytes)
            file
        }
}
