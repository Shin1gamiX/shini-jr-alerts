package com.shin1gamix.shinijralerts

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

class AlertMessagingService : FirebaseMessagingService() {
    override fun onMessageReceived(message: RemoteMessage) {
        Alerts.receive(
            this, message.data, sentAt = message.sentTime,
            allowAlarm = message.priority == RemoteMessage.PRIORITY_HIGH,
        )
    }
}
