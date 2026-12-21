package com.shin1gamix.shinijralerts

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.annotation.DrawableRes
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

private data class NotificationCue(val marker: String, @param:DrawableRes val icon: Int)

private fun AlertImportance.notificationCue(): NotificationCue = when (this) {
    AlertImportance.INFO -> NotificationCue("🔵", R.drawable.ic_notification_info)
    AlertImportance.LOW -> NotificationCue("🟢", R.drawable.ic_notification)
    AlertImportance.MEDIUM -> NotificationCue("🟠", R.drawable.ic_notification_medium)
    AlertImportance.HIGH -> NotificationCue("🔴", R.drawable.ic_notification_high)
    AlertImportance.URGENT -> NotificationCue("🚨 ${label.uppercase()} ·", R.drawable.ic_notification_urgent)
}

object Alerts {
    // Retain the original high-importance channel and its user-configured settings.
    private const val ORIGINAL_CHANNEL = "alerts"
    const val EXTRA_ID = "com.shin1gamix.shinijralerts.ALERT_ID"
    private const val NOTIFICATION_ID = 1 // The per-alert tag identifies each notification.

    private val generation = MutableStateFlow(0L)
    val changes: StateFlow<Long> = generation.asStateFlow()
    private var database: AlertStore? = null

    @Synchronized
    private fun store(context: Context): AlertStore =
        database ?: AlertStore(context.applicationContext).also { database = it }

    fun recent(context: Context): List<Alert> = store(context).recent()

    fun find(context: Context, id: String): Alert? = store(context).find(id)

    @Synchronized
    fun receive(
        context: Context,
        data: Map<String, String>,
        sentAt: Long? = null,
        allowAlarm: Boolean = true,
    ): Boolean {
        val alert = Alert.fromData(data, System.currentTimeMillis(), sentAt) ?: return false
        val evicted = store(context).insert(alert) ?: return false
        generation.value += 1
        val manager = manager(context)
        for (id in evicted) manager.cancel(id, NOTIFICATION_ID)
        if (enabled(context, alert.importance)) {
            val ringing = allowAlarm && alert.canRingAt(alert.receivedAt) &&
                UrgentAlarm.start(context, alert)
            if (!ringing) post(context, alert)
        }
        return true
    }

    fun enabled(context: Context, importance: AlertImportance? = null): Boolean {
        val manager = manager(context)
        val channels = ensureChannels(context, manager)
        val permissionGranted = Build.VERSION.SDK_INT < 33 ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (!permissionGranted || !manager.areNotificationsEnabled()) return false
        val levels = importance?.let(::listOf) ?: AlertImportance.entries
        return levels.any { level ->
            val channel = channels[channelId(level)]
            channel != null && channel.importance > NotificationManager.IMPORTANCE_NONE
        }
    }

    internal fun channelId(level: AlertImportance): String =
        if (level == AlertImportance.HIGH) ORIGINAL_CHANNEL else "alerts_${level.wireName}"

    private fun ensureChannels(context: Context, manager: NotificationManager): Map<String, NotificationChannel> {
        val existing = manager.notificationChannels.associateBy { it.id }
        val original = existing[ORIGINAL_CHANNEL]
        val changes = AlertImportance.entries.mapNotNull { level ->
            val id = channelId(level)
            val name = context.getString(R.string.importance_channel_name, level.label)
            val previous = existing[id]
            if (previous != null) {
                if (previous.name.toString() == name) return@mapNotNull null
                previous.name = name
                return@mapNotNull previous
            }
            val defaultImportance = when (level) {
                AlertImportance.INFO -> NotificationManager.IMPORTANCE_MIN
                AlertImportance.LOW -> NotificationManager.IMPORTANCE_LOW
                AlertImportance.MEDIUM -> NotificationManager.IMPORTANCE_DEFAULT
                AlertImportance.HIGH, AlertImportance.URGENT -> NotificationManager.IMPORTANCE_HIGH
            }
            // An upgrade must not re-enable or amplify alerts a user silenced on v0.1.
            val urgent = level == AlertImportance.URGENT
            val initial = if (urgent) defaultImportance
                else minOf(defaultImportance, original?.importance ?: defaultImportance)
            NotificationChannel(id, name, initial).apply {
                if (urgent) {
                    // The timed alarm owns both outputs. A channel tone would play twice.
                    setSound(null, null)
                    enableVibration(false)
                    description = "Use Setup in Shini Jr Alerts to control urgent ringing."
                } else if (original != null) {
                    if (initial >= NotificationManager.IMPORTANCE_DEFAULT) {
                        setSound(original.sound, original.audioAttributes)
                        enableVibration(original.shouldVibrate())
                    }
                    if (original.lockscreenVisibility == Notification.VISIBILITY_SECRET) {
                        lockscreenVisibility = Notification.VISIBILITY_SECRET
                    }
                }
            }
        }
        if (changes.isEmpty()) return existing
        manager.createNotificationChannels(changes)
        return manager.notificationChannels.associateBy { it.id }
    }

    private fun manager(context: Context): NotificationManager =
        requireNotNull(context.getSystemService(NotificationManager::class.java))

    internal fun notification(context: Context, alert: Alert, ringing: Boolean): Notification {
        val intent = Intent(context, MainActivity::class.java).apply {
            data = Uri.Builder().scheme("shini-jr-alerts").authority("alert").appendPath(alert.id).build()
            putExtra(EXTRA_ID, alert.id)
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        val tap = PendingIntent.getActivity(
            context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        // Some system layouts hide the accent and icon when grouping notifications.
        val cue = alert.importance.notificationCue()
        val builder = Notification.Builder(context, channelId(alert.importance))
            .setSmallIcon(cue.icon)
            .setContentTitle("${cue.marker} ${alert.title}")
            .setContentText(alert.body)
            .setStyle(Notification.BigTextStyle().bigText(alert.body))
            .setColor(alert.importance.color)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentIntent(tap)
            .setAutoCancel(!ringing)
        // Android can show subtext beside the title, which already labels urgent alerts.
        if (alert.importance != AlertImportance.URGENT) builder.setSubText(alert.importance.label)
        if (ringing) {
            val stop = Intent(context, StopAlarmReceiver::class.java).apply {
                data = intent.data
                putExtra(EXTRA_ID, alert.id)
            }
            val action = PendingIntent.getBroadcast(context, 0, stop, PendingIntent.FLAG_IMMUTABLE)
            builder.setCategory(Notification.CATEGORY_ALARM)
                .setOngoing(true)
                .setDeleteIntent(action)
                .addAction(Notification.Action.Builder(null, "Stop alarm", action).build())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            }
        }
        return builder.build()
    }

    @SuppressLint("MissingPermission") // A revocation racing delivery is handled below.
    internal fun post(context: Context, alert: Alert) {
        try {
            manager(context).notify(alert.id, NOTIFICATION_ID, notification(context, alert, ringing = false))
        } catch (_: SecurityException) {
            // Permission may have changed since enabled(). The alert is already saved.
        }
    }
}
