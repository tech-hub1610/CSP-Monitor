package com.cspmonitor.app.online

import com.cspmonitor.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class BackendResponse(
    val code: Int,
    val body: String
) {
    val isSuccess: Boolean get() = code in 200..299

    fun jsonObject(): JSONObject? = runCatching { JSONObject(body) }.getOrNull()

    fun jsonArray(): JSONArray? = runCatching { JSONArray(body) }.getOrNull()
}

/**
 * Small REST/Auth transport for the hosted backend. The publishable key is a
 * client credential; access tokens are supplied per call and nothing here is
 * ever written to logs.
 */
class BackendHttp(
    private val baseUrl: String = BuildConfig.BACKEND_URL.trimEnd('/'),
    private val publishableKey: String = BuildConfig.BACKEND_KEY
) {
    val isConfigured: Boolean get() = baseUrl.isNotBlank() && publishableKey.isNotBlank()

    suspend fun request(
        method: String,
        path: String,
        accessToken: String? = null,
        body: String? = null,
        prefer: String? = null,
        contentType: String = "application/json"
    ): BackendResponse = withContext(Dispatchers.IO) {
        if (!isConfigured) return@withContext BackendResponse(503, "")
        val connection = runCatching {
            (URL("$baseUrl$path").openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = 15_000
                readTimeout = 25_000
                setRequestProperty("apikey", publishableKey)
                setRequestProperty(
                    "Authorization",
                    "Bearer ${accessToken ?: publishableKey}"
                )
                setRequestProperty("Accept", "application/json")
                if (body != null) {
                    doOutput = true
                    setRequestProperty("Content-Type", contentType)
                }
                if (prefer != null) setRequestProperty("Prefer", prefer)
            }
        }.getOrNull() ?: return@withContext BackendResponse(503, "")

        try {
            if (body != null) {
                connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = connection.responseCode
            val text = runCatching {
                val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            }.getOrDefault("")
            BackendResponse(code, text)
        } catch (_: Throwable) {
            BackendResponse(503, "")
        } finally {
            connection.disconnect()
        }
    }

    fun encode(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    /** Uploads bytes to a Supabase Storage bucket object. */
    suspend fun uploadObject(
        bucket: String,
        objectPath: String,
        bytes: ByteArray,
        contentType: String,
        accessToken: String?,
        upsert: Boolean = true
    ): Boolean = withContext(Dispatchers.IO) {
        if (!isConfigured) return@withContext false
        var connection: HttpURLConnection? = null
        try {
            connection = (URL("$baseUrl/storage/v1/object/$bucket/$objectPath")
                .openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 20_000
                readTimeout = 60_000
                doOutput = true
                setRequestProperty("apikey", publishableKey)
                setRequestProperty("Authorization", "Bearer ${accessToken ?: publishableKey}")
                setRequestProperty("Content-Type", contentType)
                setRequestProperty("x-upsert", upsert.toString())
                setRequestProperty("Accept", "application/json")
            }
            connection.outputStream.use { it.write(bytes) }
            connection.responseCode in 200..299
        } catch (_: Throwable) {
            false
        } finally {
            connection?.disconnect()
        }
    }

    /** Deletes a Supabase Storage object. */
    suspend fun deleteObject(
        bucket: String,
        objectPath: String,
        accessToken: String?
    ): Boolean = withContext(Dispatchers.IO) {
        if (!isConfigured) return@withContext false
        var connection: HttpURLConnection? = null
        try {
            connection = (URL("$baseUrl/storage/v1/object/$bucket/$objectPath")
                .openConnection() as HttpURLConnection).apply {
                requestMethod = "DELETE"
                connectTimeout = 15_000
                readTimeout = 20_000
                setRequestProperty("apikey", publishableKey)
                setRequestProperty("Authorization", "Bearer ${accessToken ?: publishableKey}")
            }
            connection.responseCode in 200..299
        } catch (_: Throwable) {
            false
        } finally {
            connection?.disconnect()
        }
    }

    /** Downloads a Supabase Storage object, or null when it is missing. */
    suspend fun downloadObject(
        bucket: String,
        objectPath: String,
        accessToken: String?
    ): ByteArray? = withContext(Dispatchers.IO) {
        if (!isConfigured) return@withContext null
        var connection: HttpURLConnection? = null
        try {
            connection = (URL("$baseUrl/storage/v1/object/$bucket/$objectPath")
                .openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 20_000
                readTimeout = 60_000
                setRequestProperty("apikey", publishableKey)
                setRequestProperty("Authorization", "Bearer ${accessToken ?: publishableKey}")
            }
            if (connection.responseCode !in 200..299) return@withContext null
            connection.inputStream.use { it.readBytes() }
        } catch (_: Throwable) {
            null
        } finally {
            connection?.disconnect()
        }
    }
}
