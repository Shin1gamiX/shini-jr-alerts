package com.shin1gamix.shinijralerts

import android.Manifest
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.database.sqlite.SQLiteException
import android.net.Uri
import android.os.Build
import android.os.PersistableBundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.util.UUID
import kotlin.coroutines.resume

@Composable
internal fun SetupScreen(activity: ComponentActivity, resumeCount: Int) {
    var permissionResult by remember { mutableIntStateOf(0) }
    val requestPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        permissionResult++
    }
    val enabled = remember(resumeCount, permissionResult) { Alerts.enabled(activity) }
    val needsPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    var settingsError by remember { mutableStateOf(false) }
    var ringingEnabled by remember(resumeCount) { mutableStateOf(UrgentAlarm.isEnabled(activity)) }
    Column(
        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        PageHeading("Setup")
        Text(if (enabled) "Notifications enabled" else "Notifications disabled",
            style = MaterialTheme.typography.titleLarge)
        Text(when {
            needsPermission -> "Allow this app to show notifications. You can also change the permission in Android settings."
            !enabled -> "Turn on app notifications and at least one importance level in Android settings."
            else -> "Notifications show the title and message, including on the lock screen when allowed. You can adjust each importance level in Android settings."
        })
        if (needsPermission) {
            Button(onClick = { requestPermission.launch(Manifest.permission.POST_NOTIFICATIONS) }) {
                Text("Allow notifications")
            }
        }
        OutlinedButton(onClick = {
            val settings = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            settings.putExtra(Settings.EXTRA_APP_PACKAGE, activity.packageName)
            settingsError = !activity.openExternal(settings) && !activity.openExternal(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", activity.packageName, null))
            )
        }) { Text("Open notification settings") }
        if (settingsError) StatusText("Open Android Settings, then Apps, Shini Jr Alerts, and Notifications.")
        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(
                value = ringingEnabled,
                role = Role.Switch,
                onValueChange = { checked ->
                    UrgentAlarm.setEnabled(activity, checked)
                    ringingEnabled = checked
                },
            ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Ring for urgent alerts", modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleLarge)
            Switch(checked = ringingEnabled, onCheckedChange = null)
        }
        Text("Urgent alerts can ring and vibrate for up to 60 seconds, even in Silent mode. " +
            "Keep alarm volume above zero and allow alarms in Do Not Disturb.")
        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
        LocalTestControls(activity, ringingEnabled)
        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
        Text("Push delivery", style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.semantics { heading() })
        if (PushSetup.configured) {
            Text("Copy this phone’s registration token to your trusted sender for a manual push test.")
            CopyDeviceToken(activity)
        } else {
            Text("Firebase is not configured in this build. Local test notifications are available above.")
        }
    }
}

@Composable
private fun LocalTestControls(activity: ComponentActivity, ringingEnabled: Boolean) {
    val context = activity.applicationContext
    val scope = rememberCoroutineScope()
    var importance by rememberSaveable { mutableStateOf(AlertImportance.MEDIUM) }
    var testing by remember { mutableStateOf(false) }
    var status by remember(importance) { mutableStateOf<String?>(null) }

    Text("Local test", style = MaterialTheme.typography.titleLarge,
        modifier = Modifier.semantics { heading() })
    TestImportanceMenu(importance, enabled = !testing) { importance = it }
    if (importance == AlertImportance.URGENT) {
        StatusText(
            if (ringingEnabled) "This test can sound an alarm. Tap Stop alarm to silence it."
            else "Ringing is off. Turn it on above to test the alarm."
        )
    }
    OutlinedButton(enabled = !testing, onClick = {
        val selected = importance
        testing = true
        scope.launch {
            try {
                val saved = withContext(Dispatchers.IO) {
                    Alerts.receive(
                        context,
                        mapOf(
                            "id" to UUID.randomUUID().toString(),
                            "title" to "Local test",
                            "body" to "This alert was created on your phone.",
                            "importance" to selected.wireName
                        ),
                        sentAt = System.currentTimeMillis()
                    )
                }
                status = when {
                    !saved -> "Could not save the test alert. Try again."
                    Alerts.enabled(context, selected) -> "Local test notification requested."
                    else -> "Test alert saved. Enable notifications for this importance level in notification settings."
                }
            } catch (_: SQLiteException) {
                status = "Could not save the test alert. Check available storage."
            } finally {
                testing = false
            }
        }
    }) { Text("Send local test notification") }
    status?.let { StatusText(it) }
}

@Composable
private fun TestImportanceMenu(importance: AlertImportance, enabled: Boolean, choose: (AlertImportance) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { expanded = true }, enabled = enabled) {
            ImportanceLabel(importance, prefix = "Test importance · ")
            Text("▾", modifier = Modifier.padding(start = 6.dp).clearAndSetSemantics {})
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            AlertImportance.entries.forEach { option ->
                DropdownMenuItem(
                    text = { ImportanceLabel(option) },
                    modifier = Modifier.semantics { selected = option == importance },
                    onClick = {
                        choose(option)
                        expanded = false
                    }
                )
            }
        }
    }
}

@Composable
private fun CopyDeviceToken(activity: ComponentActivity) {
    val scope = rememberCoroutineScope()
    var fetching by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    OutlinedButton(enabled = !fetching, onClick = {
        fetching = true
        status = "Requesting device token…"
        scope.launch {
            try {
                val token = suspendCancellableCoroutine<String?> { continuation ->
                    PushSetup.requestToken { continuation.resume(it) }
                }
                status = when {
                    token.isNullOrBlank() -> "Could not get a token. Check internet access, Google Play services and Firebase setup."
                    !activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) ->
                        "Return to Setup and tap again to copy your token."
                    else -> {
                        val clip = ClipData.newPlainText("Device token", token)
                        clip.description.extras = PersistableBundle().apply {
                            val key = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                ClipDescription.EXTRA_IS_SENSITIVE
                            } else "android.content.extra.IS_SENSITIVE"
                            putBoolean(key, true)
                        }
                        val clipboard = activity.getSystemService(ClipboardManager::class.java)
                        if (clipboard == null) "Clipboard unavailable." else {
                            clipboard.setPrimaryClip(clip)
                            "Device token copied."
                        }
                    }
                }
            } catch (_: SecurityException) {
                status = "Could not access the device token or clipboard."
            } finally {
                fetching = false
            }
        }
    }) { Text("Copy device token") }
    status?.let { StatusText(it) }
}
