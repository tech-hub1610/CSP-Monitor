package com.cspmonitor.app

import android.app.Application
import com.cspmonitor.app.data.backup.BackupManager
import com.cspmonitor.app.data.db.CspMonitorDatabase
import com.cspmonitor.app.data.repository.AuditRepository
import com.cspmonitor.app.data.repository.CspMonitorRepository
import com.cspmonitor.app.notifications.NotificationHelper
import com.cspmonitor.app.online.AuditSyncManager
import com.cspmonitor.app.online.RemoteDeleteQueue
import com.cspmonitor.app.online.RemoteSyncManager
import com.cspmonitor.app.online.UpdateManager
import com.cspmonitor.app.security.AuthManager
import com.cspmonitor.app.security.PinSecurityManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class CspMonitorApp : Application() {
    val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val database: CspMonitorDatabase by lazy { CspMonitorDatabase.getInstance(this) }
    val repository: CspMonitorRepository by lazy { CspMonitorRepository(database) }
    val auditRepository: AuditRepository by lazy { AuditRepository(database) }
    val backupManager: BackupManager by lazy { BackupManager(this, database) }
    val pinManager: PinSecurityManager by lazy { PinSecurityManager(this) }
    val authManager: AuthManager by lazy { AuthManager(this) }
    val remoteSync: RemoteSyncManager by lazy { RemoteSyncManager(this, database, authManager) }
    val auditSync: AuditSyncManager by lazy { AuditSyncManager(this, database, authManager) }
    val updateManager: UpdateManager by lazy { UpdateManager(this) }

    override fun onCreate() {
        super.onCreate()
        RemoteDeleteQueue.init(this)
        com.cspmonitor.app.utils.ReportDownloads.cancelStale(this)
        authManager.ensureDefaults()
        NotificationHelper.ensureChannels(this)
        remoteSync.startObserving()
        auditSync.startObserving()
        updateManager.checkForUpdates()
        scheduleUpdateChecks()
        applicationScope.launch {
            repository.ensureSeeded()
        }
    }

    private fun scheduleUpdateChecks() {
        runCatching {
            val constraints = androidx.work.Constraints.Builder()
                .setRequiredNetworkType(androidx.work.NetworkType.CONNECTED)
                .build()
            val request = androidx.work.PeriodicWorkRequestBuilder<com.cspmonitor.app.online.UpdateCheckWorker>(
                6, java.util.concurrent.TimeUnit.HOURS
            ).setConstraints(constraints).build()
            androidx.work.WorkManager.getInstance(this).enqueueUniquePeriodicWork(
                com.cspmonitor.app.online.UpdateCheckWorker.UNIQUE_NAME,
                androidx.work.ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }
    }
}
