package com.cspmonitor.app.utils

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.cspmonitor.app.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.util.Locale

/**
 * Writes generated reports straight into the device Downloads folder and
 * reports progress through the notification shade. No system file picker is
 * involved, so a download is a single tap.
 */
object ReportDownloads {

    private const val CHANNEL_ID = "csp_report_downloads_v1"
    private const val SUB_FOLDER = "CSP Monitor"
    private const val NOTIFICATION_ID = 7341
    private const val LOW_HEAP_THRESHOLD = 16L * 1024L * 1024L

    /**
     * A process that dies mid-render leaves its "Downloading report" notification
     * behind. Clearing it at startup keeps the shade honest after a crash.
     */
    fun cancelStale(context: Context) {
        val appContext = context.applicationContext
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val manager =
                    appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                manager?.activeNotifications
                    ?.filter { it.notification.channelId == CHANNEL_ID }
                    ?.forEach { status ->
                        runCatching { manager.cancel(status.id) }
                    }
            }
        }
        runCatching {
            NotificationManagerCompat.from(appContext).cancel(NOTIFICATION_ID)
        }
        DownloadTracker.clear()
    }

    fun sanitizeFileName(raw: String, extension: String = "pdf"): String {
        val ext = extension.trim().trimStart('.').lowercase(Locale.US).ifBlank { "pdf" }
        val cleaned = raw
            .replace(Regex("[\\\\/:*?\"<>|\\r\\n\\t]"), "-")
            .replace(Regex("\\s+"), " ")
            .trim()
            .trim('.')
            .take(90)
            .ifBlank { "CSP Report" }
        return if (cleaned.lowercase(Locale.US).endsWith(".$ext")) cleaned else "$cleaned.$ext"
    }

    /** Report name that always carries the CSP id, e.g. `CSP-Audit_CSP-001_AUD-0001.pdf`. */
    fun reportFileName(cspId: String, auditCode: String, extension: String = "pdf"): String {
        val id = cspId.trim().ifBlank { "CSP" }
        val code = auditCode.trim()
        return sanitizeFileName(
            if (code.isBlank()) "CSP-Audit_$id" else "CSP-Audit_${id}_$code",
            extension
        )
    }

    fun needsLegacyStoragePermission(): Boolean = Build.VERSION.SDK_INT <= Build.VERSION_CODES.P

    fun hasLegacyStoragePermission(context: Context): Boolean =
        Build.VERSION.SDK_INT > Build.VERSION_CODES.P ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED

    /**
     * Saves a PDF into Downloads/CSP Monitor. Returns the user-visible location
     * on success. Failures are returned, never thrown, so callers can show a
     * friendly message instead of crashing.
     */
    suspend fun savePdf(
        context: Context,
        fileName: String,
        write: (OutputStream) -> Unit
    ): Result<String> = saveFile(
        context = context,
        fileName = fileName,
        extension = "pdf",
        mimeType = "application/pdf",
        write = write
    )

    /**
     * Saves any generated report file (PDF, Excel .xlsx, PNG image, CSV) into
     * Downloads/CSP Monitor with live progress tracking and notification updates.
     */
    suspend fun saveFile(
        context: Context,
        fileName: String,
        extension: String,
        mimeType: String,
        write: (OutputStream) -> Unit
    ): Result<String> = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val ext = extension.trim().trimStart('.').lowercase(Locale.US).ifBlank { "bin" }
        val safeName = sanitizeFileName(fileName, ext)
        DownloadTracker.start(safeName)
        notify(appContext, safeName, downloading = true)

        val runtime = Runtime.getRuntime()
        var freeHeap = runtime.maxMemory() - (runtime.totalMemory() - runtime.freeMemory())
        if (freeHeap < LOW_HEAP_THRESHOLD) {
            System.gc()
            freeHeap = runtime.maxMemory() - (runtime.totalMemory() - runtime.freeMemory())
        }
        if (freeHeap < LOW_HEAP_THRESHOLD) {
            val error = IllegalStateException(
                "Not enough free memory to build the report. Close other apps and try again."
            )
            DownloadTracker.failure(safeName, error.message.orEmpty())
            notify(appContext, safeName, downloading = false, failure = error)
            return@withContext Result.failure(error)
        }

        // Render to a cache file first so failed renders never leave 0-byte files in Downloads.
        val temp = File(appContext.cacheDir, "report_${System.currentTimeMillis()}.$ext")
        val rendered = runCatching { FileOutputStream(temp).use(write) }
        val totalBytes = temp.length()
        if (rendered.isFailure || totalBytes <= 0L) {
            val error = rendered.exceptionOrNull()
                ?: IllegalStateException("The report was empty")
            runCatching { temp.delete() }
            DownloadTracker.failure(safeName, error.message ?: "The report could not be generated")
            notify(appContext, safeName, downloading = false, failure = error)
            return@withContext Result.failure(
                error as? Exception ?: IllegalStateException(error.message ?: "The report could not be generated")
            )
        }

        var pendingUri: Uri? = null
        var legacyFile: File? = null
        val attempt = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = appContext.contentResolver
                val (uri, locationLabel) = insertMediaStoreTarget(resolver, safeName, mimeType)
                pendingUri = uri
                val stream = resolver.openOutputStream(uri)
                    ?: error("Could not open the report in Downloads")
                stream.use { target ->
                    copyWithProgress(temp, target, totalBytes, safeName) { written ->
                        notifyProgress(appContext, safeName, written, totalBytes)
                    }
                }
                resolver.update(
                    uri,
                    ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) },
                    null,
                    null
                )
                locationLabel
            } else {
                val folder = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                    SUB_FOLDER
                )
                val target = if (folder.mkdirs() || folder.isDirectory) {
                    uniqueFile(folder, safeName)
                } else {
                    val fallback = File(
                        appContext.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS),
                        SUB_FOLDER
                    )
                    fallback.mkdirs()
                    uniqueFile(fallback, safeName)
                }
                legacyFile = target
                FileOutputStream(target).use { stream ->
                    copyWithProgress(temp, stream, totalBytes, safeName) { written ->
                        notifyProgress(appContext, safeName, written, totalBytes)
                    }
                }
                target.absolutePath
            }
        }
        runCatching { temp.delete() }

        attempt.onFailure {
            pendingUri?.let { uri -> runCatching { appContext.contentResolver.delete(uri, null, null) } }
            legacyFile?.let { file -> runCatching { file.delete() } }
            DownloadTracker.failure(safeName, it.message ?: "The report could not be saved")
        }
        attempt.onSuccess { location ->
            val openUri = pendingUri?.toString() ?: legacyFile?.let { file ->
                runCatching {
                    FileProvider.getUriForFile(
                        appContext,
                        "${appContext.packageName}.fileprovider",
                        file
                    ).toString()
                }.getOrNull()
            }
            DownloadTracker.success(
                fileName = safeName,
                total = totalBytes,
                location = location,
                fileUri = openUri,
                mimeType = mimeType
            )
        }
        notify(appContext, safeName, downloading = false, failure = attempt.exceptionOrNull())
        attempt
    }

    private fun insertMediaStoreTarget(
        resolver: android.content.ContentResolver,
        safeName: String,
        mimeType: String
    ): Pair<Uri, String> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            error("MediaStore Downloads requires Android 10+")
        }
        val downloadsRel = "${Environment.DIRECTORY_DOWNLOADS}/$SUB_FOLDER"
        val primary = runCatching {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, safeName)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, downloadsRel)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: error("MediaStore.Downloads returned null")
            uri to "Downloads/$SUB_FOLDER/$safeName"
        }
        if (primary.isSuccess) return primary.getOrThrow()

        if (mimeType.startsWith("image/", ignoreCase = true)) {
            val picturesRel = "${Environment.DIRECTORY_PICTURES}/$SUB_FOLDER"
            val imgAttempt = runCatching {
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, safeName)
                    put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, picturesRel)
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: error("MediaStore.Images returned null")
                uri to "Pictures/$SUB_FOLDER/$safeName"
            }
            if (imgAttempt.isSuccess) return imgAttempt.getOrThrow()
        }

        // Fallback for strict OEMs that reject specific MIME types in Downloads
        val fallbackValues = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, safeName)
            put(MediaStore.MediaColumns.MIME_TYPE, "application/octet-stream")
            put(MediaStore.MediaColumns.RELATIVE_PATH, downloadsRel)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val fallbackUri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, fallbackValues)
            ?: throw (primary.exceptionOrNull() ?: IllegalStateException("Could not create the report in Downloads"))
        return fallbackUri to "Downloads/$SUB_FOLDER/$safeName"
    }

    private suspend fun copyWithProgress(
        source: File,
        target: OutputStream,
        total: Long,
        fileName: String,
        onProgress: (Long) -> Unit
    ) = withContext(Dispatchers.IO) {
        var written = 0L
        val buffer = ByteArray(32 * 1024)
        source.inputStream().use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                target.write(buffer, 0, read)
                written += read
                DownloadTracker.progress(fileName, written, total)
                onProgress(written)
            }
        }
        target.flush()
    }

    private fun uniqueFile(folder: File, displayName: String): File {
        var candidate = File(folder, displayName)
        if (!candidate.exists()) return candidate
        val dot = displayName.lastIndexOf('.')
        val base = if (dot > 0) displayName.substring(0, dot) else displayName
        val ext = if (dot > 0) displayName.substring(dot) else ""
        var index = 2
        while (candidate.exists() && index < 500) {
            candidate = File(folder, "$base ($index)$ext")
            index++
        }
        return candidate
    }

    private fun notifyProgress(context: Context, fileName: String, written: Long, total: Long) {
        if (total <= 0L) return
        ensureChannel(context)
        val percent = ((written * 100) / total).toInt().coerceIn(0, 100)
        // Throttle to whole-percent steps so the shade is not flooded.
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_notification)
            .setContentTitle("Downloading report · $percent%")
            .setContentText("$fileName · ${formatBytes(written)} of ${formatBytes(total)}")
            .setProgress(100, percent, false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
        runCatching {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, builder.build())
        }
    }

    private fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return "0 KB"
        val kb = bytes / 1024.0
        return if (kb < 1024.0) String.format(Locale.US, "%.0f KB", kb)
        else String.format(Locale.US, "%.1f MB", kb / 1024.0)
    }

    private fun notify(
        context: Context,
        fileName: String,
        downloading: Boolean,
        failure: Throwable? = null
    ) {
        ensureChannel(context)
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_notification)
            .setContentTitle(
                when {
                    failure != null -> "Report download failed"
                    downloading -> "Downloading report"
                    else -> "Report saved to Downloads"
                }
            )
            .setContentText(fileName)
            .setAutoCancel(!downloading)
            .setOngoing(downloading)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
        if (downloading) {
            builder.setProgress(0, 0, true)
        } else if (failure != null) {
            builder.setStyle(
                NotificationCompat.BigTextStyle().bigText(
                    "$fileName could not be saved. ${failure.message.orEmpty()}".trim()
                )
            )
        } else {
            builder.setStyle(
                NotificationCompat.BigTextStyle().bigText("$fileName is in Downloads/CSP Monitor.")
            )
        }
        runCatching {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, builder.build())
        }
    }

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "Report downloads",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shows progress when audit and CSP reports are saved to Downloads."
            }
        )
    }
}
