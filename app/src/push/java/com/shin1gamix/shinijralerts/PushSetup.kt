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

    fun requestToken(onResult: (String?) -> Unit) {
        if (!configured) {
            onResult(null)
            return
        }
        FirebaseMessaging.getInstance().token.addOnCompleteListener { task ->
            onResult(if (task.isSuccessful) task.result else null)
        }
    }
}
