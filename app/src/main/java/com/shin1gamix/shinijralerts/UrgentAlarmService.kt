package com.shin1gamix.shinijralerts

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager

/** The foreground notification is the alert itself. Never replay it after process death. */
class UrgentAlarmService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var current: Alert? = null
    private var output: AlarmOutput? = null
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val alert = UrgentAlarm.takeRequest(intent?.getStringExtra(Alerts.EXTRA_ID))
        if (alert == null) {
            stopSelfResult(startId)
            return START_NOT_STICKY
        }
        releaseOutput()
        current = alert
        try {
            val notification = Alerts.notification(this, alert, ringing = true)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(FOREGROUND_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            } else {
                startForeground(FOREGROUND_ID, notification)
            }
            UrgentAlarm.started(alert.id)
            if (!UrgentAlarm.permitted(this, alert)) {
                finishAlarm(alert)
                return START_NOT_STICKY
            }
            // Handler timeouts use uptime. Keep the CPU awake even if the screen is off.
            wakeLock = getSystemService(PowerManager::class.java)
                ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ShiniJrAlerts:Urgent")
                ?.apply { acquire(AlarmOutput.DURATION_MS + 5_000L) }
            handler.postDelayed({ finishAlarm(alert) }, AlarmOutput.DURATION_MS)
            val player = AlarmOutput(this) { finishAlarm(alert) }
            output = player
            if (!player.start()) finishAlarm(alert)
        } catch (_: RuntimeException) {
            // OEM service restrictions or unavailable audio must leave a readable alert.
            UrgentAlarm.started(alert.id)
            finishAlarm(alert)
        }
        return START_NOT_STICKY
    }

    private fun finishAlarm(alert: Alert) {
        if (current?.id != alert.id || UrgentAlarm.activeId.value != alert.id) return
        releaseOutput()
        stopForeground(STOP_FOREGROUND_REMOVE)
        UrgentAlarm.stop(this, alert.id)
        Alerts.post(this, alert)
    }

    private fun releaseOutput() {
        handler.removeCallbacksAndMessages(null)
        output?.close()
        output = null
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
    }

    override fun onDestroy() {
        releaseOutput()
        stopForeground(STOP_FOREGROUND_REMOVE)
        current?.let { UrgentAlarm.finished(it.id) }
        current = null
        super.onDestroy()
    }

    private companion object {
        const val FOREGROUND_ID = 42
    }
}
