package com.poltavalight.data

import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

/**
 * Fetches raw data from the POE (Poltavaoblenergo) website endpoints.
 * Uses a process-wide singleton OkHttpClient to share HTTP/2 connections
 * and thread pools across MainActivity, WorkManager, AlarmReceiver, and AppWidgets.
 */
class PoeApiService {

    companion object {
        private const val BASE_URL = "https://www.poe.pl.ua"
        const val GPV_URL = "$BASE_URL/customs/dynamicgpv-info.php"
        const val EMERGENCY_URL = "$BASE_URL/customs/dynamic-unloading-info.php"

        private const val BROWSER_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

        private val SHARED_CLIENT: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(9, TimeUnit.SECONDS)
                .readTimeout(9, TimeUnit.SECONDS)
                .callTimeout(13, TimeUnit.SECONDS)
                .connectionPool(ConnectionPool(4, 2, TimeUnit.MINUTES))
                .retryOnConnectionFailure(true)
                .build()
        }
    }

    /**
     * Fetch the dynamic GPV schedule page (returns HTML with tables) with 1 fast retry on transient timeout.
     */
    fun fetchGpvHtml(): String {
        val request = Request.Builder()
            .url(GPV_URL)
            .header("User-Agent", BROWSER_USER_AGENT)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "uk-UA,uk;q=0.9,en-US;q=0.8,en;q=0.7")
            .header("Upgrade-Insecure-Requests", "1")
            .header("Sec-Fetch-Dest", "document")
            .header("Sec-Fetch-Mode", "navigate")
            .header("Sec-Fetch-Site", "none")
            .header("Cache-Control", "no-cache")
            .build()

        var lastError: Exception? = null
        for (attempt in 0..1) {
            try {
                SHARED_CLIENT.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IOException("HTTP ${response.code}: ${response.message}")
                    }
                    val body = response.body?.string()
                    if (body.isNullOrBlank()) {
                        throw IOException("Порожня відповідь від poe.pl.ua")
                    }
                    return body
                }
            } catch (e: Exception) {
                lastError = e
                if (attempt == 0 && e !is UnknownHostException) {
                    try {
                        Thread.sleep(450L)
                    } catch (_: InterruptedException) {
                        Thread.currentThread().interrupt()
                        break
                    }
                } else {
                    break
                }
            }
        }

        val err = lastError
        val humanMsg = when (err) {
            is UnknownHostException -> "Немає інтернету або сайт poe.pl.ua недоступний"
            is SocketTimeoutException -> "Час очікування poe.pl.ua вичерпано (вимкніть закордонний VPN)"
            else -> "Помилка зв'язку з poe.pl.ua: ${err?.message ?: "невідома помилка"}"
        }
        throw IOException(humanMsg, err)
    }

    /**
     * Fetch emergency outage info (returns JSON array).
     */
    fun fetchEmergencyJson(): String {
        val request = Request.Builder()
            .url(EMERGENCY_URL)
            .header("User-Agent", BROWSER_USER_AGENT)
            .header("Accept", "application/json, text/plain, */*")
            .header("Accept-Language", "uk-UA,uk;q=0.9,en;q=0.8")
            .header("Cache-Control", "no-cache")
            .build()

        return try {
            SHARED_CLIENT.newCall(request).execute().use { response ->
                if (!response.isSuccessful) "[]" else (response.body?.string() ?: "[]")
            }
        } catch (_: Exception) {
            "[]"
        }
    }
}
