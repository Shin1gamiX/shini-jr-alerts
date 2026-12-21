package com.shin1gamix.shinijralerts

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

/** FCM may deliver a fresh ID while Setup is closed. Never display the ID or put it in saved UI state. */
internal class DeviceRegistration(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("push_registration", Context.MODE_PRIVATE)

    enum class Status { NONE, READY, CHANGED }

    val installationId: String? get() = prefs.getString("fid", null)
    val status: Status
        get() = when {
            installationId == null -> Status.NONE
            prefs.getBoolean("changed", false) -> Status.CHANGED
            else -> Status.READY
        }

    val updates = callbackFlow {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> trySend(status) }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        trySend(status)
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }.distinctUntilChanged()

    fun registered(id: String) {
        if (id.isBlank() || id == installationId) return
        val replacing = prefs.getBoolean("registered_before", false)
        prefs.edit {
            putString("fid", id)
            putBoolean("registered_before", true)
            putBoolean("changed", replacing)
        }
    }

    fun unregistered(id: String) {
        if (id == installationId) prefs.edit { remove("fid") }
    }

    fun copied(id: String) {
        if (id == installationId) prefs.edit { remove("changed") }
    }
}
