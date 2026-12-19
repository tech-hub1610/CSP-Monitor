package com.cspmonitor.app.welcome

import android.content.Context
import com.cspmonitor.app.BuildConfig

/**
 * Coordinates the welcome banner image pipeline: pick cached photos, fetch a
 * fresh set from Pixabay when the cache is stale or empty, download and store
 * the photos, then hand decoded bitmaps back to the UI.
 */
class WelcomeBannerRepository(
    context: Context,
    private val client: PixabayImageClient = PixabayImageClient(BuildConfig.PIXABAY_API_KEY)
) {
    private val cache = WelcomeBannerCache(context.applicationContext)
    private val attemptLock = Any()
    private val lastAttemptAt = mutableMapOf<WelcomeTimeSlot, Long>()

    suspend fun cached(slot: WelcomeTimeSlot): List<BannerBitmap> =
        cache.cachedImages(slot).shuffled()

    /**
     * Fetches a new collection only when the cached collection is stale, empty,
     * or [force] is set. Returns null when no refresh was needed or possible.
     */
    suspend fun refreshIfStale(
        slot: WelcomeTimeSlot,
        force: Boolean = false
    ): List<BannerBitmap>? {
        if (!client.isConfigured) return null
        if (!force && cache.isFresh(slot, CACHE_TTL_MS)) return null

        val now = System.currentTimeMillis()
        synchronized(attemptLock) {
            val lastAttempt = lastAttemptAt[slot] ?: 0L
            if (now - lastAttempt < RETRY_BACKOFF_MS) return null
            lastAttemptAt[slot] = now
        }

        val photos = linkedMapOf<Long, PixabayPhoto>()
        for (query in slot.queries.shuffled().take(QUERIES_PER_REFRESH)) {
            client.search(query, perPage = 10).forEach { photo ->
                photos.putIfAbsent(photo.id, photo)
            }
            if (photos.size >= TARGET_IMAGES) break
        }
        if (photos.isEmpty()) return null

        val stored = mutableListOf<CachedBannerImage>()
        for (photo in photos.values.take(TARGET_IMAGES)) {
            val bytes = client.download(photo.imageUrl) ?: continue
            val fileName = cache.saveImage(slot, photo.id, bytes) ?: continue
            stored += CachedBannerImage(photo.id, fileName)
            if (stored.size >= TARGET_IMAGES) break
        }
        if (stored.isEmpty()) return null

        cache.writeSlot(slot, System.currentTimeMillis(), stored)
        return cache.cachedImages(slot).shuffled()
    }

    companion object {
        const val ROTATION_INTERVAL_MS = 30 * 60 * 1000L
        const val CACHE_TTL_MS = 4 * 60 * 60 * 1000L
        const val RETRY_BACKOFF_MS = 5 * 60 * 1000L
        private const val TARGET_IMAGES = 8
        private const val QUERIES_PER_REFRESH = 2
    }
}
