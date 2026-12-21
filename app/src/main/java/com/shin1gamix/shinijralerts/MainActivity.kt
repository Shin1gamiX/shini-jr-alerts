package com.shin1gamix.shinijralerts

import android.content.ActivityNotFoundException
import android.content.Intent
import android.database.sqlite.SQLiteException
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.net.toUri
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val NightColors = darkColorScheme(
    primary = Color(0xFFC7B5FF),
    onPrimary = Color(0xFF201732),
    background = Color(0xFF121119),
    surface = Color(0xFF121119),
    surfaceContainer = Color(0xFF242132),
    surfaceContainerHigh = Color(0xFF292538),
    onSurface = Color(0xFFF8F7FF),
    onSurfaceVariant = Color(0xFFC5C3D2),
    outline = Color(0xFFB5B1C9),
    outlineVariant = Color(0xFF383544),
)

private val DayColors = lightColorScheme(
    primary = Color(0xFF614599),
    onPrimary = Color.White,
    background = Color(0xFFFCFBFF),
    surface = Color(0xFFFCFBFF),
    surfaceContainer = Color(0xFFEFEAF9),
    surfaceContainerHigh = Color(0xFFEAE3FA),
    onSurface = Color(0xFF1F1A2B),
    onSurfaceVariant = Color(0xFF504C5C),
    outline = Color(0xFF605B70),
    outlineVariant = Color(0xFFDBD5E4),
)

class MainActivity : ComponentActivity() {
    private var alertId by mutableStateOf<String?>(null)
    private var showSetup by mutableStateOf(false)
    private var resumeCount by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        alertId = if (savedInstanceState == null) intent.getStringExtra(Alerts.EXTRA_ID)
            else savedInstanceState.getString(Alerts.EXTRA_ID)
        showSetup = savedInstanceState?.getBoolean("setup") == true
        enableEdgeToEdge()
        setContent {
            MaterialTheme(colorScheme = if (isSystemInDarkTheme()) NightColors else DayColors) {
                Surface(modifier = Modifier.fillMaxSize()) { App() }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.getStringExtra(Alerts.EXTRA_ID)?.let {
            showSetup = false
            alertId = it
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString(Alerts.EXTRA_ID, alertId)
        outState.putBoolean("setup", showSetup)
        super.onSaveInstanceState(outState)
    }

    override fun onResume() {
        super.onResume()
        resumeCount++
    }

    private fun goToInbox() {
        alertId = null
        showSetup = false
    }

    @Composable
    private fun App() {
        val selected = alertId
        val inInbox = selected == null && !showSetup
        val inboxState = rememberSaveableStateHolder()
        val activeAlarm by UrgentAlarm.activeId.collectAsState()
        LaunchedEffect(selected, activeAlarm) {
            if (selected != null && selected == activeAlarm) UrgentAlarm.stop(applicationContext, selected)
        }
        BackHandler(enabled = !inInbox, onBack = ::goToInbox)
        Column(
            modifier = Modifier.fillMaxSize().safeDrawingPadding(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(modifier = Modifier.widthIn(max = 680.dp).fillMaxSize()) {
                activeAlarm?.let { id ->
                    Button(
                        onClick = { UrgentAlarm.stop(applicationContext, id) },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
                            .semantics { liveRegion = LiveRegionMode.Assertive },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFFA20C73), contentColor = Color.White
                        ),
                    ) { Text("Stop alarm") }
                }
                if (!inInbox) {
                    TextButton(onClick = ::goToInbox, modifier = Modifier.padding(start = 16.dp, top = 4.dp)) {
                        Text("Back to alerts")
                    }
                    HorizontalDivider()
                }
                val generation by Alerts.changes.collectAsState()
                when {
                    selected != null -> Details(selected, generation)
                    showSetup -> SetupScreen(this@MainActivity, resumeCount)
                    else -> inboxState.SaveableStateProvider("inbox") {
                        RecentAlerts(
                            generation = generation,
                            resumeCount = resumeCount,
                            onSetup = { showSetup = true },
                            onOpen = { alertId = it },
                        )
                    }
                }
            }
        }
    }

    @Composable
    private fun Details(id: String, generation: Long) {
        var alert by remember(id) { mutableStateOf<Alert?>(null) }
        var status by remember(id) { mutableStateOf<String?>("Loading alert…") }
        var linkError by remember(id) { mutableStateOf<String?>(null) }
        LaunchedEffect(id, generation, resumeCount) {
            try {
                alert = withContext(Dispatchers.IO) { Alerts.find(applicationContext, id) }
                status = if (alert == null) "This alert is no longer in recent alerts." else null
            } catch (_: SQLiteException) {
                status = "Could not read this alert from device storage."
            }
        }
        Column(modifier = Modifier.verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            status?.let { StatusText(it) }
            alert?.let { item ->
                PageHeading(item.title)
                ImportanceLabel(item.importance)
                val date = DetailDate.format(Instant.ofEpochMilli(item.timestamp).atZone(ZoneId.systemDefault()))
                val event = if (item.sentAt != null) "Sent" else "Received"
                Text("$event $date", style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                SelectionContainer { Text(item.body, style = MaterialTheme.typography.bodyLarge) }
                item.link?.let { url ->
                    SelectionContainer { Text(url, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    Button(onClick = {
                        linkError = if (isSafeHttpsLink(url) &&
                            openExternal(Intent(Intent.ACTION_VIEW, url.toUri().normalizeScheme())
                                .addCategory(Intent.CATEGORY_BROWSABLE))) null
                        else "This link could not be opened."
                    }) { Text("Open HTTPS link") }
                }
                linkError?.let { StatusText(it) }
                HorizontalDivider()
                SelectionContainer { Text("Alert ID  " + item.id, style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
}

@Composable
internal fun ImportanceLabel(importance: AlertImportance, prefix: String = "") {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).background(Color(importance.color), CircleShape))
        Text(prefix + importance.label, style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface)
    }
}

internal fun ComponentActivity.openExternal(intent: Intent): Boolean = try {
    startActivity(intent)
    true
} catch (_: ActivityNotFoundException) {
    false
} catch (_: SecurityException) {
    false
}

@Composable
internal fun PageHeading(text: String) {
    Text(text, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.semantics { heading() })
}

@Composable
internal fun StatusText(text: String) {
    Text(text, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }.padding(bottom = 8.dp),
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

private val DetailDate = DateTimeFormatter.ofPattern("EEEE, d MMMM uuuu · HH:mm", Locale.ENGLISH)
