package com.cspmonitor.app.notifications

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.cspmonitor.app.MainActivity
import com.cspmonitor.app.R
import com.cspmonitor.app.data.db.AppSettingsEntity
import com.cspmonitor.app.data.db.CspMonitorDatabase
import com.cspmonitor.app.data.db.NotificationSettingsEntity
import com.cspmonitor.app.data.db.ReportCycleEntity
import com.cspmonitor.app.data.repository.ReportCalculator
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Calendar

object NotificationHelper {
    const val CHANNEL_REPORTING = "csp_reporting_reminders_v8"
    const val CHANNEL_FOLLOWUPS = "csp_followup_reminders_v8"
    const val CHANNEL_BACKUP = "csp_backup_reminders_v8"
    const val CHANNEL_UPDATES = "csp_update_alerts_v2"

    private const val CHANNEL_REPORTING_DND = "csp_reporting_reminders_v8_dnd"
    private const val CHANNEL_FOLLOWUPS_DND = "csp_followup_reminders_v8_dnd"
    private const val CHANNEL_UPDATES_DND = "csp_update_alerts_v2_dnd"

    const val DEFAULT_SOUND_KEY = "notif_chime"

    private val SOUND_LABELS = linkedMapOf(
        "notif_chime" to "Emerald Chime",
        "notif_success" to "Success Chime",
        "notif_soft" to "Soft Bell",
        "notif_urgent" to "Urgent Pulse",
        "notif_pop" to "Soft Pop",
        "notif_bell" to "Alert Bell"
    )

    private val LEGACY_CHANNEL_IDS = buildList {
        addAll(
            listOf(
                "csp_reporting_reminders", "csp_followup_reminders", "csp_backup_reminders",
                "csp_reporting_reminders_v2", "csp_followup_reminders_v2", "csp_backup_reminders_v2",
                "csp_reporting_reminders_v3", "csp_followup_reminders_v3", "csp_backup_reminders_v3",
                "csp_reporting_reminders_v4", "csp_followup_reminders_v4", "csp_backup_reminders_v4",
                "csp_reporting_reminders_v5", "csp_followup_reminders_v5", "csp_backup_reminders_v5",
                "csp_reporting_reminders_v6", "csp_followup_reminders_v6", "csp_backup_reminders_v6",
                "csp_reporting_reminders_v7", "csp_followup_reminders_v7", "csp_backup_reminders_v7",
                "csp_update_alerts_v1"
            )
        )
        SOUND_LABELS.keys.forEach { key ->
            add("csp_reporting_reminders_v5_$key")
            add("csp_followup_reminders_v5_$key")
            add("csp_backup_reminders_v5_$key")
        }
    }

    @Volatile
    private var activePlayer: MediaPlayer? = null

    private fun normalizeSoundKey(soundKey: String): String =
        if (SOUND_LABELS.containsKey(soundKey)) soundKey else DEFAULT_SOUND_KEY

    fun resolveSoundRawRes(soundKey: String): Int = when (normalizeSoundKey(soundKey)) {
        "notif_pop" -> R.raw.notif_pop
        "notif_bell" -> R.raw.notif_bell
        "notif_success" -> R.raw.notif_success
        "notif_soft" -> R.raw.notif_soft
        "notif_urgent" -> R.raw.notif_urgent
        else -> R.raw.notif_chime
    }

    fun resolveSoundUri(context: Context, soundKey: String): Uri {
        val rawId = resolveSoundRawRes(soundKey)
        return Uri.parse("android.resource://${context.packageName}/$rawId")
    }

    private fun hasDndPolicyAccess(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return false
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        return nm?.isNotificationPolicyAccessGranted == true
    }

    /**
     * Android O+ locks a channel's sound and bypassDnd flag after creation, so the app:
     * 1) Switches to dedicated `_dnd` channels once DND policy access is granted so `setBypassDnd(true)`
     *    takes effect immediately without requiring app reinstall.
     * 2) Plays the selected tone from the app itself, using `USAGE_ALARM` when DND/silent mode is active
     *    and DND bypass is permitted so Android does not mute `USAGE_NOTIFICATION`.
     */
    private fun channelBaseFor(channelBaseId: String, useDndChannel: Boolean): String = when {
        channelBaseId.startsWith("csp_reporting_reminders") ->
            if (useDndChannel) CHANNEL_REPORTING_DND else CHANNEL_REPORTING
        channelBaseId.startsWith("csp_followup_reminders") ->
            if (useDndChannel) CHANNEL_FOLLOWUPS_DND else CHANNEL_FOLLOWUPS
        channelBaseId.startsWith("csp_backup_reminders") -> CHANNEL_BACKUP
        channelBaseId.startsWith("csp_update_alerts") ->
            if (useDndChannel) CHANNEL_UPDATES_DND else CHANNEL_UPDATES
        else -> channelBaseId
    }

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        LEGACY_CHANNEL_IDS.forEach { oldId ->
            runCatching { nm.deleteNotificationChannel(oldId) }
        }

        val canBypassDnd = nm.isNotificationPolicyAccessGranted
        if (canBypassDnd) {
            runCatching { nm.deleteNotificationChannel(CHANNEL_REPORTING) }
            runCatching { nm.deleteNotificationChannel(CHANNEL_FOLLOWUPS) }
            runCatching { nm.deleteNotificationChannel(CHANNEL_UPDATES) }
        } else {
            runCatching { nm.deleteNotificationChannel(CHANNEL_REPORTING_DND) }
            runCatching { nm.deleteNotificationChannel(CHANNEL_FOLLOWUPS_DND) }
            runCatching { nm.deleteNotificationChannel(CHANNEL_UPDATES_DND) }
        }

        val channels = listOf(
            NotificationChannel(
                if (canBypassDnd) CHANNEL_REPORTING_DND else CHANNEL_REPORTING,
                "Reporting & Deadline Reminders",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Hourly cycle reminders when hourly reporting is active"
                enableVibration(true)
                setSound(null, null)
                setBypassDnd(canBypassDnd)
            },
            NotificationChannel(
                if (canBypassDnd) CHANNEL_FOLLOWUPS_DND else CHANNEL_FOLLOWUPS,
                "Follow-up & Target Reminders",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Scheduled and overdue follow-up reminders"
                enableVibration(true)
                setSound(null, null)
                setBypassDnd(canBypassDnd)
            },
            NotificationChannel(
                CHANNEL_BACKUP,
                "Backup & System Reminders",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Offline database backup reminders"
                setSound(null, null)
            },
            NotificationChannel(
                if (canBypassDnd) CHANNEL_UPDATES_DND else CHANNEL_UPDATES,
                "App updates",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "New CSP Monitor versions published to all users"
                enableVibration(true)
                setBypassDnd(canBypassDnd)
            }
        )
        channels.forEach { nm.createNotificationChannel(it) }
    }

    /**
     * Alerts every signed-in user when a newer APK is published. The tap opens
     * the app, where the update dialog offers Download and Install.
     */
    fun notifyUpdateAvailable(
        context: Context,
        versionName: String,
        mandatory: Boolean
    ) {
        ensureChannels(context)
        val flags = android.content.Intent.FLAG_ACTIVITY_NEW_TASK or
            android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP
        val intent = android.content.Intent(context, com.cspmonitor.app.MainActivity::class.java)
            .apply {
                addFlags(flags)
                putExtra("open_updates", true)
            }
        val pending = android.app.PendingIntent.getActivity(
            context,
            9_211,
            intent,
            android.app.PendingIntent.FLAG_UPDATE_CURRENT or
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M)
                    android.app.PendingIntent.FLAG_IMMUTABLE else 0
        )
        val resolvedUpdateChannel = channelBaseFor(CHANNEL_UPDATES, hasDndPolicyAccess(context))
        val builder = androidx.core.app.NotificationCompat.Builder(context, resolvedUpdateChannel)
            .setSmallIcon(R.drawable.ic_stat_notification)
            .setContentTitle(
                if (mandatory) "Required update · CSP Monitor $versionName"
                else "CSP Monitor $versionName is available"
            )
            .setContentText("Tap to download and install the latest version.")
            .setStyle(
                androidx.core.app.NotificationCompat.BigTextStyle()
                    .bigText("CSP Monitor $versionName is ready. Tap to download and install it in the app.")
            )
            .setAutoCancel(true)
            .setPriority(androidx.core.app.NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(pending)
        runCatching {
            androidx.core.app.NotificationManagerCompat.from(context)
                .notify(9_211, builder.build())
        }
    }

    fun playNotificationSound(
        context: Context,
        soundKey: String = DEFAULT_SOUND_KEY,
        bypassDndIfPermitted: Boolean = true,
        onFinished: (() -> Unit)? = null
    ) {
        val appCtx = context.applicationContext
        val nm = appCtx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        val am = appCtx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val inDnd = Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
            nm != null &&
            nm.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL
        val ringerMuted = am != null && am.ringerMode != AudioManager.RINGER_MODE_NORMAL
        val policyGranted = hasDndPolicyAccess(appCtx)
        val useAlarmStream = bypassDndIfPermitted && policyGranted && (inDnd || ringerMuted)

        val audioAttrs = AudioAttributes.Builder()
            .setUsage(if (useAlarmStream) AudioAttributes.USAGE_ALARM else AudioAttributes.USAGE_NOTIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        try {
            activePlayer?.run {
                runCatching { stop() }
                runCatching { release() }
            }
            activePlayer = null

            val rawId = resolveSoundRawRes(soundKey)
            val player = MediaPlayer().apply {
                setAudioAttributes(audioAttrs)
                val afd = appCtx.resources.openRawResourceFd(rawId)
                setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                afd.close()
                setOnCompletionListener { mp ->
                    runCatching { mp.release() }
                    if (activePlayer === mp) activePlayer = null
                    onFinished?.invoke()
                }
                setOnErrorListener { mp, _, _ ->
                    runCatching { mp.release() }
                    if (activePlayer === mp) activePlayer = null
                    onFinished?.invoke()
                    true
                }
                prepare()
                start()
            }
            activePlayer = player
            return
        } catch (_: Throwable) {
        }

        // Fallback to RingtoneManager / ToneGenerator
        try {
            val uri = RingtoneManager.getDefaultUri(
                if (useAlarmStream) RingtoneManager.TYPE_ALARM else RingtoneManager.TYPE_NOTIFICATION
            )
            val ringtone = RingtoneManager.getRingtone(appCtx, uri)
            if (ringtone != null) {
                ringtone.audioAttributes = audioAttrs
                ringtone.play()
                onFinished?.invoke()
                return
            }
        } catch (_: Throwable) {
        }
        runCatching {
            val stream = if (useAlarmStream) AudioManager.STREAM_ALARM else AudioManager.STREAM_NOTIFICATION
            ToneGenerator(stream, 100).startTone(ToneGenerator.TONE_PROP_BEEP2, 350)
        }
        onFinished?.invoke()
    }

    fun showNotification(
        context: Context,
        channelId: String,
        notificationId: Int,
        title: String,
        message: String,
        withSound: Boolean = true,
        soundKey: String = DEFAULT_SOUND_KEY,
        bypassDndIfPermitted: Boolean = true,
        onSoundFinished: (() -> Unit)? = null
    ) {
        ensureChannels(context)
        val canBypassDnd = bypassDndIfPermitted && hasDndPolicyAccess(context)
        val resolvedChannelId = channelBaseFor(channelId, canBypassDnd)
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            context,
            notificationId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val soundUri = resolveSoundUri(context, soundKey)
        val builder = NotificationCompat.Builder(context, resolvedChannelId)
            .setSmallIcon(R.drawable.ic_stat_notification)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(if (canBypassDnd) NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setOnlyAlertOnce(false)
            .setContentIntent(pi)

        if (withSound) {
            // Channels are silent, so play the chosen tone from the app itself: this works on
            // every OEM, where per-channel custom sounds are often ignored.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                playNotificationSound(
                    context = context,
                    soundKey = soundKey,
                    bypassDndIfPermitted = bypassDndIfPermitted,
                    onFinished = onSoundFinished
                )
            } else {
                builder.setSound(soundUri)
                onSoundFinished?.invoke()
            }
            builder.setDefaults(NotificationCompat.DEFAULT_VIBRATE)
        } else {
            builder.setSilent(true)
            onSoundFinished?.invoke()
        }

        try {
            NotificationManagerCompat.from(context).notify(notificationId, builder.build())
        } catch (_: SecurityException) {
            // Permission not granted on Android 13+
        }
    }
}

class ReminderWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        // Periodic WorkManager reminders are disabled; notifications fire only at set cycle slots
        // when hourly reporting is active.
        return Result.success()
    }
}

class ReminderAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pendingResult = goAsync()
        val appCtx = context.applicationContext
        val title = intent.getStringExtra("title") ?: "CSP Monitor Reminder"
        val body = intent.getStringExtra("body") ?: "Check pending CSP reports."
        val channel = intent.getStringExtra("channel") ?: NotificationHelper.CHANNEL_REPORTING
        val id = intent.getIntExtra("notifId", 2001)
        val cycleId = intent.getStringExtra("cycleId").orEmpty()

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = CspMonitorDatabase.getInstance(appCtx)
                val appSet = db.settingsAndCommsDao().getAppSettings() ?: AppSettingsEntity()
                val ns = db.settingsAndCommsDao().getNotificationSettings() ?: NotificationSettingsEntity()
                if (!ns.notificationsEnabled || !appSet.hourlyReportingActive || !ns.hourlyReminder) {
                    return@launch
                }
                val cycle = if (cycleId.isNotBlank()) db.reportCycleDao().getById(cycleId) else null
                if (cycleId.isNotBlank() && (cycle == null || !cycle.isEnabled)) {
                    return@launch
                }

                val bypassDnd = appSet.dndBypassChoice != "NEVER"
                val soundDone = CompletableDeferred<Unit>()
                NotificationHelper.showNotification(
                    context = appCtx,
                    channelId = channel,
                    notificationId = id,
                    title = title,
                    message = body,
                    withSound = ns.soundEnabled,
                    soundKey = ns.soundKey,
                    bypassDndIfPermitted = bypassDnd,
                    onSoundFinished = { soundDone.complete(Unit) }
                )

                if (cycle != null) {
                    val am = appCtx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
                    ReminderScheduler.scheduleCycleSlotAlarm(
                        context = appCtx,
                        am = am,
                        requestCode = id,
                        cycleId = cycle.id,
                        hhmm = cycle.scheduledTime,
                        title = "Hourly Cycle Reminder: ${cycle.label}",
                        body = "Time for ${cycle.label} CSP reporting slot (${ReportCalculator.formatTime12Hr(cycle.scheduledTime)}).",
                        sound = ns.soundEnabled,
                        soundKey = ns.soundKey,
                        forceNextDay = true
                    )
                }

                if (ns.soundEnabled) {
                    withTimeoutOrNull(3_500L) { soundDone.await() }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}

object ReminderScheduler {
    private const val WORK_NAME = "csp_monitor_periodic_reminders"
    private const val DAILY_REQ_CODE = 5000

    fun scheduleAllReminders(
        context: Context,
        enabled: Boolean,
        hourlyActive: Boolean,
        hourlyReminderEnabled: Boolean,
        dailyReminderTimeHHmm: String,
        cycles: List<ReportCycleEntity>,
        soundEnabled: Boolean,
        soundKey: String = NotificationHelper.DEFAULT_SOUND_KEY
    ) {
        val wm = WorkManager.getInstance(context)
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

        wm.cancelUniqueWork(WORK_NAME)
        cancelAlarm(context, am, DAILY_REQ_CODE)
        for (i in 0..30) {
            cancelAlarm(context, am, 5100 + i)
        }

        if (!enabled || !hourlyActive || !hourlyReminderEnabled) {
            return
        }

        cycles.filter { it.isEnabled }.forEachIndexed { idx, cycle ->
            if (idx <= 30) {
                scheduleCycleSlotAlarm(
                    context = context,
                    am = am,
                    requestCode = 5100 + idx,
                    cycleId = cycle.id,
                    hhmm = cycle.scheduledTime,
                    title = "Hourly Cycle Reminder: ${cycle.label}",
                    body = "Time for ${cycle.label} CSP reporting slot (${ReportCalculator.formatTime12Hr(cycle.scheduledTime)}).",
                    sound = soundEnabled,
                    soundKey = soundKey
                )
            }
        }
    }

    internal fun scheduleCycleSlotAlarm(
        context: Context,
        am: AlarmManager,
        requestCode: Int,
        cycleId: String,
        hhmm: String,
        title: String,
        body: String,
        sound: Boolean,
        soundKey: String,
        forceNextDay: Boolean = false
    ) {
        val mins = ReportCalculator.parseHHmmToMinutes(hhmm) ?: return
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, mins / 60)
            set(Calendar.MINUTE, mins % 60)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (forceNextDay || timeInMillis <= System.currentTimeMillis()) {
                add(Calendar.DAY_OF_YEAR, 1)
            }
        }
        val intent = Intent(context, ReminderAlarmReceiver::class.java).apply {
            putExtra("title", title)
            putExtra("body", body)
            putExtra("channel", NotificationHelper.CHANNEL_REPORTING)
            putExtra("notifId", requestCode)
            putExtra("cycleId", cycleId)
            putExtra("sound", sound)
            putExtra("soundKey", soundKey)
        }
        val pi = PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, cal.timeInMillis, pi)
        } else {
            am.set(AlarmManager.RTC_WAKEUP, cal.timeInMillis, pi)
        }
    }

    private fun cancelAlarm(context: Context, am: AlarmManager, requestCode: Int) {
        val intent = Intent(context, ReminderAlarmReceiver::class.java)
        val pi = PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pi != null) {
            am.cancel(pi)
        }
    }
}
