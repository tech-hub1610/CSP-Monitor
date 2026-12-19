package com.cspmonitor.app.utils

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import kotlin.math.max

enum class DownloadPhase { PREPARING, SAVING, DONE, FAILED }

/**
 * One download shown in the global progress modal. Reports are generated and
 * written on-device, so the byte count is the real number of bytes written into
 * Downloads rather than a network estimate.
 */
data class DownloadProgress(
    val fileName: String,
    val phase: DownloadPhase,
    val writtenBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val startedAt: Long = System.currentTimeMillis(),
    val message: String = "",
    val fileUri: String? = null,
    val mimeType: String = ""
) {
    val percent: Int
        get() = when {
            phase == DownloadPhase.DONE -> 100
            totalBytes <= 0L -> 0
            else -> ((writtenBytes * 100) / totalBytes).toInt().coerceIn(0, 100)
        }

    val isActive: Boolean
        get() = phase == DownloadPhase.PREPARING || phase == DownloadPhase.SAVING

    /** Estimated seconds remaining based on the average write speed so far. */
    val etaSeconds: Long?
        get() {
            if (phase != DownloadPhase.SAVING) return null
            if (totalBytes <= 0L || writtenBytes <= 0L) return null
            val elapsedMs = max(1L, System.currentTimeMillis() - startedAt)
            val bytesPerMs = writtenBytes.toDouble() / elapsedMs
            if (bytesPerMs <= 0.0) return null
            val remaining = totalBytes - writtenBytes
            if (remaining <= 0L) return 0L
            return max(1L, (remaining / bytesPerMs / 1000.0).toLong())
        }

    fun sizeLabel(): String = "${formatBytes(writtenBytes)} / ${formatBytes(totalBytes)}"

    fun etaLabel(): String {
        val eta = etaSeconds ?: return "Estimating…"
        return if (eta <= 0L) "Finishing…" else "About ${eta}s left"
    }

    companion object {
        fun formatBytes(bytes: Long): String {
            if (bytes <= 0L) return "0 KB"
            val kb = bytes / 1024.0
            if (kb < 1024.0) return String.format(Locale.US, "%.0f KB", kb)
            return String.format(Locale.US, "%.1f MB", kb / 1024.0)
        }
    }
}

/**
 * Process-wide download state so any screen can show the same animated modal.
 * A single download runs at a time; starting another replaces the previous one.
 */
object DownloadTracker {
    private val _state = MutableStateFlow<DownloadProgress?>(null)
    val state: StateFlow<DownloadProgress?> = _state.asStateFlow()

    fun start(fileName: String) {
        _state.value = DownloadProgress(
            fileName = fileName,
            phase = DownloadPhase.PREPARING,
            startedAt = System.currentTimeMillis(),
            message = "Preparing report…"
        )
    }

    fun progress(fileName: String, written: Long, total: Long) {
        val current = _state.value
        _state.value = if (current != null && current.fileName == fileName) {
            current.copy(
                phase = DownloadPhase.SAVING,
                writtenBytes = written,
                totalBytes = total,
                message = "Saving to Downloads…"
            )
        } else {
            DownloadProgress(
                fileName = fileName,
                phase = DownloadPhase.SAVING,
                writtenBytes = written,
                totalBytes = total,
                startedAt = System.currentTimeMillis(),
                message = "Saving to Downloads…"
            )
        }
    }

    fun success(
        fileName: String,
        total: Long,
        location: String,
        fileUri: String? = null,
        mimeType: String = ""
    ) {
        _state.value = DownloadProgress(
            fileName = fileName,
            phase = DownloadPhase.DONE,
            writtenBytes = total,
            totalBytes = total,
            message = location,
            fileUri = fileUri,
            mimeType = mimeType
        )
    }

    fun failure(fileName: String, reason: String) {
        _state.value = DownloadProgress(
            fileName = fileName,
            phase = DownloadPhase.FAILED,
            message = reason
        )
    }

    fun clear() {
        _state.value = null
    }
}
