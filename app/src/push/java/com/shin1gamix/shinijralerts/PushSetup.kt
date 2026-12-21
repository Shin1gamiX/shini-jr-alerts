package com.shin1gamix.shinijralerts

import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging

object PushSetup {
    val configured: Boolean
        get() = try {
            FirebaseApp.getInstance()
            true
        } catch (_: IllegalStateException) {
            false
        }

    fun register(onFailure: () -> Unit) {
        // The task has no ID result. Only the service callback confirms registration.
        try {
            FirebaseMessaging.getInstance().register().addOnCompleteListener {
                if (!it.isSuccessful) onFailure()
            }
        } catch (_: IllegalStateException) {
            onFailure()
        }
    }
}
