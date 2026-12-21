package com.shin1gamix.shinijralerts

import android.annotation.SuppressLint
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

// AGP 9.1 lint only recognizes the deprecated onNewToken. Remove when it recognizes onRegistered.
@SuppressLint("MissingFirebaseInstanceTokenRefresh")
class AlertMessagingService : FirebaseMessagingService() {
    override fun onRegistered(installationId: String) {
        DeviceRegistration(this).registered(installationId)
        // After the owner opts in, let FCM renew registration even with the UI closed.
        val messaging = FirebaseMessaging.getInstance()
        if (!messaging.isAutoInitEnabled) messaging.isAutoInitEnabled = true
    }

    override fun onUnregistered(installationId: String) {
        DeviceRegistration(this).unregistered(installationId)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        Alerts.receive(
            this, message.data, sentAt = message.sentTime,
            allowAlarm = message.priority == RemoteMessage.PRIORITY_HIGH,
        )
    }
}
