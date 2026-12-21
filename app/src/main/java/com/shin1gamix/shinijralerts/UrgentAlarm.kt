package com.shin1gamix.shinijralerts

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** One alarm at a time. An action from an old notification cannot silence a newer alert. */
internal object UrgentAlarm {
    private const val RING = "ring_for_urgent"
    private val currentId = MutableStateFlow<String?>(null)
    val activeId: StateFlow<String?> = currentId.asStateFlow()
    private var pending: Alert? = null

    private fun preferences(context: Context) =
        context.getSharedPreferences("alarm_settings", Context.MODE_PRIVATE)

    fun isEnabled(context: Context): Boolean = preferences(context).getBoolean(RING, true)

    @Synchronized
    fun setEnabled(context: Context, enabled: Boolean) {
        preferences(context).edit { putBoolean(RING, enabled) }
        if (!enabled) currentId.value?.let { stop(context, it) }
    }

    fun permitted(context: Context, alert: Alert): Boolean {
        if (!isEnabled(context) || !alert.canRingAt(System.currentTimeMillis())) return false
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        val channel = manager.getNotificationChannel(Alerts.channelId(AlertImportance.URGENT))
            ?: return false
        return manager.areNotificationsEnabled() &&
            channel.importance >= NotificationManager.IMPORTANCE_DEFAULT &&
            manager.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_NONE
    }

    @Synchronized
    fun start(context: Context, alert: Alert): Boolean {
        if (!permitted(context, alert)) return false
        val service = Intent(context, UrgentAlarmService::class.java)
            .putExtra(Alerts.EXTRA_ID, alert.id)
        try {
            // Android can restrict background starts, including downgraded FCM delivery.
            context.startForegroundService(service) ?: return false
        } catch (_: IllegalStateException) {
            return false
        } catch (_: SecurityException) {
            return false
        }
        pending = alert
        return true
    }

    @Synchronized
    fun takeRequest(id: String?): Alert? = pending?.takeIf { it.id == id }?.also { pending = null }

    fun started(id: String) {
        currentId.value = id
    }

    @Synchronized
    fun stop(context: Context, id: String) {
        if (!currentId.compareAndSet(id, null)) return
        // A later start must get a chance to promote the service before it is stopped.
        if (pending == null) context.stopService(Intent(context, UrgentAlarmService::class.java))
    }

    fun finished(id: String) {
        currentId.compareAndSet(id, null)
    }
}

class StopAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        intent.getStringExtra(Alerts.EXTRA_ID)?.let { UrgentAlarm.stop(context, it) }
    }
}
