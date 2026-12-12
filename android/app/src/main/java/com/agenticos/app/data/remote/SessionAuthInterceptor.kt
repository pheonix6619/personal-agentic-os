package com.agenticos.app.data.remote

import com.agenticos.app.data.local.PreferencesStore
import kotlinx.coroutines.runBlocking
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.Response
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PersistentSessionCookieJar @Inject constructor(
    private val preferencesStore: PreferencesStore,
) : CookieJar {
    @Volatile
    private var cachedSessionValue: String? = null

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        val sessionCookie = cookies.firstOrNull { it.name == "aos_session" } ?: return
        if (sessionCookie.expiresAt <= System.currentTimeMillis() || sessionCookie.value.isBlank()) {
            cachedSessionValue = ""
            runBlocking { preferencesStore.saveSessionCookie("") }
        } else {
            cachedSessionValue = sessionCookie.value
            runBlocking { preferencesStore.saveSessionCookie(sessionCookie.value) }
        }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val value = cachedSessionValue ?: preferencesStore.readSessionCookieSync().also {
            cachedSessionValue = it
        }
        if (value.isBlank()) return emptyList()
        return listOf(
            Cookie.Builder()
                .name("aos_session")
                .value(value)
                .domain(url.host)
                .path("/")
                .build()
        )
    }

    fun clearMemoryCache() {
        cachedSessionValue = ""
    }
}

@Singleton
class CsrfInterceptor @Inject constructor(
    private val preferencesStore: PreferencesStore,
) : Interceptor {
    @Volatile
    private var cachedCsrf: String? = null

    fun setToken(token: String) {
        cachedCsrf = token
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val method = request.method.uppercase()
        val needsCsrf = method in setOf("POST", "PUT", "PATCH", "DELETE")
        if (!needsCsrf) return chain.proceed(request)

        val token = cachedCsrf ?: preferencesStore.readCsrfTokenSync().also {
            cachedCsrf = it
        }
        if (token.isBlank()) return chain.proceed(request)

        val mutated = request.newBuilder()
            .header("X-CSRF-Token", token)
            .build()
        return chain.proceed(mutated)
    }
}
