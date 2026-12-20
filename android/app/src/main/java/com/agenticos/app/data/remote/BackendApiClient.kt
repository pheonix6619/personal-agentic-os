package com.agenticos.app.data.remote

import com.agenticos.app.data.local.PreferencesStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton

class ApiHttpException(val code: Int, override val message: String) : IOException(message)

@Singleton
class BackendApiClient @Inject constructor(
    @Named("standard") val okHttpClient: OkHttpClient,
    private val preferencesStore: PreferencesStore,
    val json: Json,
) {
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    suspend fun baseUrl(): String = preferencesStore.currentServerUrl()

    suspend fun <T> get(
        path: String,
        deserializer: DeserializationStrategy<T>,
        overrideBaseUrl: String? = null,
    ): T = execute("GET", path, null, deserializer, overrideBaseUrl)

    suspend fun <T> postJson(
        path: String,
        bodyJson: String,
        deserializer: DeserializationStrategy<T>,
        overrideBaseUrl: String? = null,
    ): T = execute("POST", path, bodyJson, deserializer, overrideBaseUrl)

    suspend fun <T> patchJson(
        path: String,
        bodyJson: String,
        deserializer: DeserializationStrategy<T>,
    ): T = execute("PATCH", path, bodyJson, deserializer, null)

    suspend fun <T> putJson(
        path: String,
        bodyJson: String,
        deserializer: DeserializationStrategy<T>,
    ): T = execute("PUT", path, bodyJson, deserializer, null)

    suspend fun delete(path: String): Unit = withContext(Dispatchers.IO) {
        val url = "${baseUrl()}$path"
        val req = Request.Builder().url(url).delete().build()
        okHttpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw ApiHttpException(resp.code, parseError(resp.body?.string().orEmpty(), resp.code))
            }
        }
    }

    suspend fun uploadMultipart(path: String, filename: String, bytes: ByteArray): AttachmentDto =
        withContext(Dispatchers.IO) {
            val url = "${baseUrl()}$path"
            val body = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart(
                    "file",
                    filename,
                    bytes.toRequestBody("image/jpeg".toMediaType()),
                )
                .build()
            val req = Request.Builder().url(url).post(body).build()
            okHttpClient.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw ApiHttpException(resp.code, parseError(raw, resp.code))
                }
                json.decodeFromString(AttachmentDto.serializer(), raw)
            }
        }

    suspend fun postJsonForBytes(path: String, bodyJson: String): ByteArray =
        withContext(Dispatchers.IO) {
            val url = "${baseUrl()}$path"
            val req = Request.Builder()
                .url(url)
                .post(bodyJson.toRequestBody(jsonMedia))
                .build()
            okHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw ApiHttpException(resp.code, parseError(resp.body?.string().orEmpty(), resp.code))
                }
                resp.body?.bytes() ?: ByteArray(0)
            }
        }

    suspend fun uploadAudioForStt(wavBytes: ByteArray, language: String): ServerSttResponseDto =
        withContext(Dispatchers.IO) {
            val url = "${baseUrl()}/api/voice/stt"
            val body = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("language", language)
                .addFormDataPart(
                    "file",
                    "speech.wav",
                    wavBytes.toRequestBody("audio/wav".toMediaType()),
                )
                .build()
            val req = Request.Builder().url(url).post(body).build()
            okHttpClient.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw ApiHttpException(resp.code, parseError(raw, resp.code))
                }
                json.decodeFromString(ServerSttResponseDto.serializer(), raw)
            }
        }

    suspend fun downloadBytes(relativeOrFullUrl: String): Pair<ByteArray, String?> =
        withContext(Dispatchers.IO) {
            val url = if (relativeOrFullUrl.startsWith("http")) relativeOrFullUrl else "${baseUrl()}$relativeOrFullUrl"
            val req = Request.Builder().url(url).get().build()
            okHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw ApiHttpException(resp.code, parseError(resp.body?.string().orEmpty(), resp.code))
                }
                val bytes = resp.body?.bytes() ?: ByteArray(0)
                bytes to resp.header("Content-Type")
            }
        }

    suspend fun downloadFileStreaming(
        relativeOrFullUrl: String,
        destFile: File,
        expectedSha256: String? = null,
        onProgress: suspend (progress: Float, downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _, _ -> },
    ): File = withContext(Dispatchers.IO) {
        val url = if (relativeOrFullUrl.startsWith("http")) relativeOrFullUrl else "${baseUrl()}$relativeOrFullUrl"
        val req = Request.Builder().url(url).get().build()
        destFile.parentFile?.mkdirs()
        val partFile = File(destFile.parentFile, "${destFile.name}.part")
        try {
            okHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw ApiHttpException(resp.code, parseError(resp.body?.string().orEmpty(), resp.code))
                }
                val body = resp.body ?: throw IOException("Empty download response body")
                val totalBytes = body.contentLength()
                val digest = MessageDigest.getInstance("SHA-256")
                var bytesReadTotal = 0L
                var lastReportMs = 0L
                val buffer = ByteArray(16 * 1024)
                partFile.outputStream().use { out ->
                    body.byteStream().use { input ->
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            out.write(buffer, 0, read)
                            digest.update(buffer, 0, read)
                            bytesReadTotal += read
                            val now = android.os.SystemClock.elapsedRealtime()
                            if (now - lastReportMs >= 80L) {
                                lastReportMs = now
                                val fraction = if (totalBytes > 0L) {
                                    (bytesReadTotal.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                                } else {
                                    0f
                                }
                                onProgress(fraction, bytesReadTotal, totalBytes)
                            }
                        }
                    }
                }
                require(bytesReadTotal > 0L) { "Downloaded APK is empty" }
                val actualSha = digest.digest().joinToString("") { "%02x".format(it) }
                val expected = expectedSha256?.trim().orEmpty()
                if (expected.isNotEmpty()) {
                    require(actualSha.equals(expected, ignoreCase = true)) {
                        "APK SHA-256 verification failed"
                    }
                }
                onProgress(1f, bytesReadTotal, if (totalBytes > 0L) totalBytes else bytesReadTotal)
            }
            if (destFile.exists()) destFile.delete()
            if (!partFile.renameTo(destFile)) {
                partFile.copyTo(destFile, overwrite = true)
                partFile.delete()
            }
            destFile
        } catch (err: Exception) {
            partFile.delete()
            throw err
        }
    }

    private suspend fun <T> execute(
        method: String,
        path: String,
        bodyJson: String?,
        deserializer: DeserializationStrategy<T>,
        overrideBaseUrl: String?,
    ): T = withContext(Dispatchers.IO) {
        val host = (overrideBaseUrl ?: baseUrl()).trimEnd('/')
        val reqBuilder = Request.Builder().url("$host$path")
        when (method) {
            "GET" -> reqBuilder.get()
            "POST" -> reqBuilder.post((bodyJson ?: "{}").toRequestBody(jsonMedia))
            "PATCH" -> reqBuilder.patch((bodyJson ?: "{}").toRequestBody(jsonMedia))
            "PUT" -> reqBuilder.put((bodyJson ?: "{}").toRequestBody(jsonMedia))
        }
        okHttpClient.newCall(reqBuilder.build()).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw ApiHttpException(resp.code, parseError(raw, resp.code))
            }
            json.decodeFromString(deserializer, raw)
        }
    }

    private fun parseError(raw: String, code: Int): String {
        if (raw.isBlank()) return "HTTP $code"
        return runCatching {
            val obj = json.parseToJsonElement(raw).jsonObject
            obj["detail"]?.jsonPrimitive?.content ?: "HTTP $code"
        }.getOrDefault("HTTP $code")
    }
}
