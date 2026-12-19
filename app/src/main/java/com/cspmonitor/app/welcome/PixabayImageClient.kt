package com.cspmonitor.app.welcome

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class PixabayPhoto(
    val id: Long,
    val imageUrl: String
)

/**
 * Minimal Pixabay client built on HttpURLConnection so the app does not need an
 * extra networking dependency. The API key is supplied by the caller and is
 * never written to logs.
 */
class PixabayImageClient(private val apiKey: String) {

    val isConfigured: Boolean get() = apiKey.isNotBlank()

    suspend fun search(query: String, perPage: Int = 10): List<PixabayPhoto> =
        withContext(Dispatchers.IO) {
            if (!isConfigured) return@withContext emptyList()
            val encodedQuery = URLEncoder.encode(query, "UTF-8")
            val endpoint = "https://pixabay.com/api/?" +
                "key=$apiKey" +
                "&q=$encodedQuery" +
                "&image_type=photo" +
                "&orientation=horizontal" +
                "&safesearch=true" +
                "&order=popular" +
                "&per_page=${perPage.coerceIn(3, 20)}" +
                "&page=1"
            val connection = runCatching {
                (URL(endpoint).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 10_000
                    readTimeout = 15_000
                    requestMethod = "GET"
                    setRequestProperty("Accept", "application/json")
                }
            }.getOrNull() ?: return@withContext emptyList()

            try {
                if (connection.responseCode !in 200..299) return@withContext emptyList()
                val body = connection.inputStream.bufferedReader().use { it.readText() }
                val hits = JSONObject(body).optJSONArray("hits") ?: return@withContext emptyList()
                buildList {
                    for (index in 0 until hits.length()) {
                        val hit = hits.optJSONObject(index) ?: continue
                        val id = hit.optLong("id")
                        val url = hit.optString("largeImageURL")
                            .ifBlank { hit.optString("webformatURL") }
                            .ifBlank { hit.optString("previewURL") }
                        if (id > 0L && url.isNotBlank()) {
                            add(PixabayPhoto(id = id, imageUrl = url))
                        }
                    }
                }
            } catch (_: Throwable) {
                emptyList()
            } finally {
                connection.disconnect()
            }
        }

    suspend fun download(url: String): ByteArray? = withContext(Dispatchers.IO) {
        if (url.isBlank()) return@withContext null
        val connection = runCatching {
            (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 20_000
                requestMethod = "GET"
            }
        }.getOrNull() ?: return@withContext null

        try {
            if (connection.responseCode !in 200..299) return@withContext null
            connection.inputStream.use { it.readBytes() }
        } catch (_: Throwable) {
            null
        } finally {
            connection.disconnect()
        }
    }
}
