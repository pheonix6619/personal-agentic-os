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
import java.io.IOException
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
