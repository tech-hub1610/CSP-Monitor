package com.cspmonitor.app.online

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.cspmonitor.app.CspMonitorApp
import com.cspmonitor.app.notifications.NotificationHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Periodic release check so installed copies discover a newly published APK
 * without the user opening the About screen. A notification is posted when a
 * newer version exists; the in-app dialog then handles download and install.
 */
class UpdateCheckWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        runCatching {
            val app = applicationContext as? CspMonitorApp ?: return@runCatching Result.failure()
            val settings = app.database.settingsAndCommsDao().getAppSettings() ?: com.cspmonitor.app.data.db.AppSettingsEntity()
            if (!settings.updateNotificationsEnabled) return@runCatching Result.success()
            val manifest = app.updateManager.pollForUpdate() ?: return@runCatching Result.success()
            val prefs = applicationContext.getSharedPreferences(WORK_PREFS, Context.MODE_PRIVATE)
            val lastNotified = prefs.getInt(KEY_LAST_NOTIFIED, 0)
            if (manifest.versionCode > lastNotified) {
                NotificationHelper.notifyUpdateAvailable(
                    applicationContext,
                    manifest.versionName,
                    manifest.mandatory
                )
                prefs.edit().putInt(KEY_LAST_NOTIFIED, manifest.versionCode).apply()
            }
            Result.success()
        }.getOrElse { Result.retry() }
    }

    companion object {
        const val UNIQUE_NAME = "csp_monitor_update_check"
        private const val WORK_PREFS = "update_worker"
        private const val KEY_LAST_NOTIFIED = "last_notified_version"
    }
}
