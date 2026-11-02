package com.patreondl.app.api

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit

class SessionExpiredException : IOException("Session Patreon expirée")

class HttpStatusException(val code: Int, url: String) : IOException("HTTP $code sur ${url.substringBefore('?')}")

/**
 * Client HTTP partagé. Le cookie passe par un intercepteur réseau : il est évalué à chaque saut,
 * donc une redirection vers un CDN ne l'emporte jamais avec elle.
 */
class PatreonHttp(
    baseUrl: String,
    userAgent: String,
    private val cookie: () -> String?,
    private val minApiIntervalMs: Long = 400,
    private val retryBaseMs: Long = 2_000,
) {
    val base: HttpUrl = baseUrl.toHttpUrl()
    private val cookieHosts = setOf(base.host, base.host.removePrefix("www."), "www." + base.host.removePrefix("www."))
    private val apiLock = Mutex()
    private var lastApiCall = 0L
    private val json = Json { ignoreUnknownKeys = true }

    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .addInterceptor(Interceptor { chain ->
            chain.proceed(chain.request().newBuilder().header("User-Agent", userAgent).build())
        })
        .addNetworkInterceptor(Interceptor { chain ->
            val request = chain.request()
            val value = cookie()
            if (value != null && request.url.host in cookieHosts) {
                chain.proceed(request.newBuilder().header("Cookie", value).build())
            } else {
                chain.proceed(request.newBuilder().removeHeader("Cookie").build())
            }
        })
        .build()

    suspend fun getJson(url: String): JsonObject {
        apiLock.withLock {
            val wait = lastApiCall + minApiIntervalMs - System.currentTimeMillis()
            if (wait > 0) delay(wait)
            lastApiCall = System.currentTimeMillis()
        }
        val request = Request.Builder().url(url).header("Accept", "application/vnd.api+json").build()
        return open(request).use { response ->
            withContext(Dispatchers.IO) {
                json.parseToJsonElement(response.body!!.string()).jsonObject
            }
        }
    }

    /** Ouvre une réponse réussie ; la session expirée et les erreurs HTTP remontent en exceptions. */
    suspend fun open(request: Request): Response {
        var attempt = 0
        while (true) {
            val response = try {
                withContext(Dispatchers.IO) { client.newCall(request).execute() }
            } catch (error: IOException) {
                if (attempt >= MAX_RETRIES) throw error
                delay(backoff(attempt++))
                continue
            }
            val code = response.code
            when {
                response.isSuccessful -> return response
                code == 401 && isApi(request) -> {
                    response.close()
                    throw SessionExpiredException()
                }
                (code == 429 || code >= 500) && attempt < MAX_RETRIES -> {
                    val retryAfter = response.header("Retry-After")?.toLongOrNull()?.times(1000)
                    response.close()
                    delay(retryAfter ?: backoff(attempt))
                    attempt++
                }
                else -> {
                    response.close()
                    throw HttpStatusException(code, request.url.toString())
                }
            }
        }
    }

    private fun isApi(request: Request): Boolean =
        request.url.host in cookieHosts && request.url.encodedPath.startsWith("/api/")

    private fun backoff(attempt: Int): Long = retryBaseMs shl attempt

    private companion object {
        const val MAX_RETRIES = 4
    }
}
