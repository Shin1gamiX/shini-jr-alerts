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
import androidx.compose.material3.AlertDialog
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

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
            RegistrationControls(activity)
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
            ImportanceLabel(importance, modifier = Modifier.weight(1f, fill = false),
                prefix = "Test importance · ")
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
private fun RegistrationControls(activity: ComponentActivity) {
    val registration = remember(activity) { DeviceRegistration(activity) }
    val state by registration.updates.collectAsState(initial = registration.status)
    var confirm by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf(false) }
    var status by remember(state == DeviceRegistration.Status.NONE) { mutableStateOf<String?>(null) }

    LaunchedEffect(pending, state) {
        if (state != DeviceRegistration.Status.NONE) {
            pending = false
            if (state == DeviceRegistration.Status.CHANGED) status = null
        } else if (pending) {
            delay(30_000)
            pending = false
            status = "Still waiting for Firebase. Check your connection and Google Play services, then retry."
        }
    }

    if (state == DeviceRegistration.Status.NONE) {
        Text("Register with Firebase to get this phone’s installation ID. If you already receive alerts, " +
            "have your sender ready before switching.")
        OutlinedButton(enabled = !pending, onClick = { confirm = true }) {
            Text(if (pending) "Registering…" else "Register this phone")
        }
        if (confirm) {
            AlertDialog(
                onDismissRequest = { confirm = false },
                title = { Text("Register this phone?") },
                text = { Text("This replaces the previous device token. Push alerts will pause until you " +
                    "give the new installation ID to your sender. Saved alerts stay on this phone.") },
                confirmButton = {
                    Button(onClick = {
                        confirm = false
                        pending = true
                        status = null
                        PushSetup.register {
                            pending = false
                            status = "Registration failed. Check your connection, Google Play services and Firebase setup."
                        }
                    }) { Text("Register") }
                },
                dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } }
            )
        }
    } else {
        if (state == DeviceRegistration.Status.CHANGED) {
            StatusText("Your installation ID changed. Update your sender to keep receiving alerts.")
        }
        Text("Registered with Firebase. Share the installation ID privately with your sender. " +
            "If you already updated your sender, no further action is needed.")
        OutlinedButton(onClick = { status = copyInstallationId(activity, registration) }) {
            Text("Copy installation ID")
        }
    }
    status?.let { StatusText(it) }
}

private fun copyInstallationId(activity: ComponentActivity, registration: DeviceRegistration): String {
    val id = registration.installationId ?: return "Registration changed. Try again."
    if (!activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
        return "Return to Setup to copy your installation ID."
    }
    val clipboard = activity.getSystemService(ClipboardManager::class.java) ?: return "Clipboard unavailable."
    val clip = ClipData.newPlainText("Firebase installation ID", id)
    clip.description.extras = PersistableBundle().apply {
        val key = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ClipDescription.EXTRA_IS_SENSITIVE
        } else "android.content.extra.IS_SENSITIVE"
        putBoolean(key, true)
    }
    return try {
        clipboard.setPrimaryClip(clip)
        registration.copied(id)
        "Installation ID copied. Keep it private."
    } catch (_: SecurityException) {
        "Could not access the clipboard."
    }
}
