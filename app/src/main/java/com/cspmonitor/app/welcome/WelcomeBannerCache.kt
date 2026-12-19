package com.cspmonitor.app.welcome

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class CachedBannerImage(
    val id: Long,
    val fileName: String
)

data class CachedBannerSlot(
    val fetchedAt: Long,
    val images: List<CachedBannerImage>
)

data class BannerBitmap(
    val id: Long,
    val bitmap: Bitmap
)

/**
 * Disk cache for banner photos. Images live in noBackupFilesDir so they survive
 * normal cache eviction and app restarts without being included in backups.
 */
class WelcomeBannerCache(context: Context) {

    private val root = File(context.noBackupFilesDir, "welcome_banner")
    private val indexFile = File(root, "index.json")
    private val lock = Any()

    suspend fun read(slot: WelcomeTimeSlot): CachedBannerSlot? = withContext(Dispatchers.IO) {
        synchronized(lock) { readIndex()[slot.name] }
    }

    suspend fun saveImage(slot: WelcomeTimeSlot, photoId: Long, bytes: ByteArray): String? =
        withContext(Dispatchers.IO) {
            runCatching {
                if (!root.exists()) root.mkdirs()
                val fileName = "${slot.name}_${photoId}.jpg"
                val target = File(root, fileName)
                val temp = File(root, "$fileName.tmp")
                temp.writeBytes(bytes)
                if (target.exists()) target.delete()
                if (!temp.renameTo(target)) {
                    temp.copyTo(target, overwrite = true)
                    temp.delete()
                }
                fileName
            }.getOrNull()
        }

    suspend fun writeSlot(
        slot: WelcomeTimeSlot,
        fetchedAt: Long,
        images: List<CachedBannerImage>
    ) = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val index = readIndex().toMutableMap()
            index[slot.name] = CachedBannerSlot(fetchedAt, images)
            writeIndex(index)
            pruneSlotFiles(slot, images)
        }
    }

    suspend fun cachedImages(slot: WelcomeTimeSlot): List<BannerBitmap> =
        withContext(Dispatchers.IO) {
            val entry = synchronized(lock) { readIndex()[slot.name] } ?: return@withContext emptyList()
            entry.images.mapNotNull { image ->
                decode(File(root, image.fileName))?.let { BannerBitmap(image.id, it) }
            }
        }

    suspend fun isFresh(slot: WelcomeTimeSlot, ttlMillis: Long): Boolean =
        withContext(Dispatchers.IO) {
            val entry = synchronized(lock) { readIndex()[slot.name] } ?: return@withContext false
            entry.images.isNotEmpty() &&
                System.currentTimeMillis() - entry.fetchedAt < ttlMillis
        }

    private fun readIndex(): Map<String, CachedBannerSlot> {
        if (!indexFile.exists()) return emptyMap()
        return runCatching {
            val rootObject = JSONObject(indexFile.readText())
            buildMap {
                rootObject.keys().forEach { slotName ->
                    val slotObject = rootObject.optJSONObject(slotName) ?: return@forEach
                    val array = slotObject.optJSONArray("images") ?: return@forEach
                    val images = buildList {
                        for (index in 0 until array.length()) {
                            val image = array.optJSONObject(index) ?: continue
                            val id = image.optLong("id")
                            val fileName = image.optString("file")
                            if (id > 0L && fileName.isNotBlank()) {
                                add(CachedBannerImage(id, fileName))
                            }
                        }
                    }
                    if (images.isNotEmpty()) {
                        put(slotName, CachedBannerSlot(slotObject.optLong("fetchedAt"), images))
                    }
                }
            }
        }.getOrDefault(emptyMap())
    }

    private fun writeIndex(index: Map<String, CachedBannerSlot>) {
        runCatching {
            if (!root.exists()) root.mkdirs()
            val rootObject = JSONObject()
            index.forEach { (slotName, entry) ->
                val images = JSONArray()
                entry.images.forEach { image ->
                    images.put(
                        JSONObject()
                            .put("id", image.id)
                            .put("file", image.fileName)
                    )
                }
                rootObject.put(
                    slotName,
                    JSONObject()
                        .put("fetchedAt", entry.fetchedAt)
                        .put("images", images)
                )
            }
            val temp = File(root, "index.json.tmp")
            temp.writeText(rootObject.toString())
            if (indexFile.exists()) indexFile.delete()
            if (!temp.renameTo(indexFile)) {
                temp.copyTo(indexFile, overwrite = true)
                temp.delete()
            }
        }
    }

    private fun pruneSlotFiles(slot: WelcomeTimeSlot, keep: List<CachedBannerImage>) {
        val keepNames = keep.map { it.fileName }.toSet()
        root.listFiles()
            ?.filter { file ->
                file.isFile &&
                    file.name.startsWith("${slot.name}_") &&
                    file.name != "index.json" &&
                    !file.name.endsWith(".tmp") &&
                    file.name !in keepNames
            }
            ?.forEach { it.delete() }
    }

    private fun decode(file: File): Bitmap? {
        if (!file.exists()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= MAX_WIDTH) {
            sample *= 2
        }
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        val decoded = runCatching {
            BitmapFactory.decodeFile(file.absolutePath, options)
        }.getOrNull() ?: return null
        if (decoded.width <= MAX_WIDTH) return decoded
        val scale = MAX_WIDTH.toFloat() / decoded.width.toFloat()
        val scaled = runCatching {
            Bitmap.createScaledBitmap(
                decoded,
                MAX_WIDTH,
                (decoded.height * scale).toInt().coerceAtLeast(1),
                true
            )
        }.getOrNull()
        if (scaled != null && scaled !== decoded) {
            decoded.recycle()
            return scaled
        }
        return decoded
    }

    private companion object {
        const val MAX_WIDTH = 1080
    }
}
