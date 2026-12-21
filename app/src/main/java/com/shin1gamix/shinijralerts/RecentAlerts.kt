package com.shin1gamix.shinijralerts

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.sqlite.SQLiteException
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val ShortDate = DateTimeFormatter.ofPattern("d MMM uuuu", Locale.ENGLISH)
private val Weekday = DateTimeFormatter.ofPattern("EEEE", Locale.ENGLISH)
private val ClockTime = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH)

internal data class AlertDay(val date: LocalDate, val alerts: List<Alert>, val headerIndex: Int)

internal fun groupByDay(alerts: List<Alert>, zone: ZoneId): List<AlertDay> {
    // The database returns the timeline in descending order, even for delayed pushes.
    val groups = alerts.groupBy { Instant.ofEpochMilli(it.timestamp).atZone(zone).toLocalDate() }
    var index = 0
    return groups.map { (date, messages) ->
        val day = AlertDay(date, messages, index)
        index += 1 + messages.size
        day
    }
}

@Composable
internal fun RecentAlerts(
    generation: Long,
    resumeCount: Int,
    onSetup: () -> Unit,
    onOpen: (String) -> Unit,
) {
    val context = LocalContext.current.applicationContext
    var alerts by remember { mutableStateOf<List<Alert>?>(null) }
    var readFailed by remember { mutableStateOf(false) }
    LaunchedEffect(generation, resumeCount) {
        try {
            alerts = withContext(Dispatchers.IO) { Alerts.recent(context) }
            readFailed = false
        } catch (_: SQLiteException) {
            readFailed = true
        }
    }
    RecentAlertsHeader(onSetup)
    val messages = alerts
    when {
        readFailed -> InboxStatus("Could not read alerts from device storage.")
        messages == null -> InboxStatus("Loading alerts…")
        messages.isEmpty() -> InboxStatus("No alerts yet.")
        else -> {
            val (today, zone) = rememberLocalDay(resumeCount)
            val days = remember(messages, zone) { groupByDay(messages, zone) }
            Timeline(days, today, zone, onOpen)
        }
    }
}

@Composable
private fun rememberLocalDay(resumeCount: Int): Pair<LocalDate, ZoneId> {
    val context = LocalContext.current
    fun localDay(): Pair<LocalDate, ZoneId> {
        val zone = ZoneId.systemDefault()
        return LocalDate.now(zone) to zone
    }
    var current by remember(resumeCount) { mutableStateOf(localDay()) }
    DisposableEffect(context, resumeCount) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                current = localDay()
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_DATE_CHANGED)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        context.registerReceiver(receiver, filter)
        onDispose { context.unregisterReceiver(receiver) }
    }
    return current
}

@Composable
private fun InboxStatus(message: String) {
    Column(Modifier.padding(20.dp)) { StatusText(message) }
}

@Composable
private fun RecentAlertsHeader(onSetup: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(
            painter = painterResource(R.drawable.dot_blossie),
            contentDescription = null,
            modifier = Modifier.size(42.dp).clip(CircleShape),
        )
        Text("Recent alerts",
            modifier = Modifier.weight(1f).padding(horizontal = 9.dp).semantics { heading() },
            fontSize = 27.sp, lineHeight = 32.sp, fontWeight = FontWeight.SemiBold,
            letterSpacing = (-0.5).sp)
        Surface(onClick = onSetup, shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Text("Setup", color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(vertical = 9.dp, horizontal = 17.dp),
                style = MaterialTheme.typography.labelLarge)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Timeline(
    days: List<AlertDay>,
    today: LocalDate,
    zone: ZoneId,
    onOpen: (String) -> Unit,
) {
    val listState = rememberLazyListState()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // On short screens the calendar scrolls away so the messages remain reachable.
        val pinCalendar = maxHeight >= 420.dp && LocalDensity.current.fontScale <= 1.5f
        val firstHeader = if (pinCalendar) 0 else 1
        val visibleDay by remember(days, listState, firstHeader) {
            derivedStateOf {
                val index = listState.firstVisibleItemIndex - firstHeader
                days.lastOrNull { it.headerIndex <= index } ?: days.first()
            }
        }
        // The last day may not have enough rows to scroll its heading to the top.
        var target by rememberSaveable(days.first().date) { mutableStateOf<LocalDate?>(null) }
        val scrolling = listState.isScrollInProgress
        LaunchedEffect(scrolling) { if (scrolling) target = null }
        val selected = days.firstOrNull { it.date == target } ?: visibleDay
        val calendar = @Composable {
            WeekNavigator(days, selected.date) { day ->
                target = day.date
                listState.requestScrollToItem(day.headerIndex + firstHeader)
            }
        }
        Column {
            if (pinCalendar) calendar()
            LazyColumn(state = listState, contentPadding = PaddingValues(bottom = 16.dp)) {
                if (!pinCalendar) item(key = "calendar") { calendar() }
                days.forEachIndexed { dayIndex, day ->
                    stickyHeader(key = "day:${day.date}") {
                        DayHeading(day, today, showDivider = dayIndex > 0)
                    }
                    itemsIndexed(day.alerts, key = { _, alert -> "alert:${alert.id}" }) { index, alert ->
                        AlertRow(alert, zone, index < day.alerts.lastIndex) { onOpen(alert.id) }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DayHeading(day: AlertDay, today: LocalDate, showDivider: Boolean) {
    val name = when (day.date) {
        today -> "Today"
        today.minusDays(1) -> "Yesterday"
        else -> Weekday.format(day.date)
    }
    Column(Modifier.background(MaterialTheme.colorScheme.surface)) {
        if (showDivider) HorizontalDivider(Modifier.padding(horizontal = 20.dp))
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 9.dp)
                .semantics(mergeDescendants = true) { heading() },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FlowRow(Modifier.weight(1f).padding(end = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(name, fontSize = 19.sp, lineHeight = 25.sp, fontWeight = FontWeight.SemiBold)
                Text(ShortDate.format(day.date), fontSize = 14.sp, lineHeight = 25.sp,
                    color = MaterialTheme.colorScheme.outline)
            }
            Text(alertCount(day.alerts.size), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.outline)
        }
    }
}

internal fun alertCount(count: Int) = if (count == 1) "1 alert" else "$count alerts"

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AlertRow(alert: Alert, zone: ZoneId, connected: Boolean, onClick: () -> Unit) {
    val dark = isSystemInDarkTheme()
    val tint = when (alert.importance) {
        AlertImportance.INFO -> if (dark) Color(0xFF95BBFF) else Color(0xFF185CA8)
        AlertImportance.LOW -> if (dark) Color(0xFF77DCB5) else Color(0xFF126C4D)
        AlertImportance.MEDIUM -> if (dark) Color(0xFFFFBF73) else Color(0xFF895005)
        AlertImportance.HIGH -> if (dark) Color(0xFFFF8791) else Color(0xFFBD263B)
        AlertImportance.URGENT -> urgentAccent(dark)
    }
    val line = MaterialTheme.colorScheme.outlineVariant
    val time = ClockTime.format(Instant.ofEpochMilli(alert.timestamp).atZone(zone))
    val stackTime = LocalDensity.current.fontScale > 1.25f
    val dotX = if (stackTime) 6.dp else with(LocalDensity.current) { 16.sp.toDp() * 3.8f }
    val timeAndLevel = @Composable {
        Text(time, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium)
        if (alert.importance == AlertImportance.URGENT) {
            UrgentBadge(if (stackTime) Modifier else Modifier.padding(vertical = 2.dp))
        } else {
            Text(alert.importance.label, fontSize = 13.sp, lineHeight = 20.sp,
                fontWeight = FontWeight.Medium, color = tint)
        }
        if (alert.sentAt == null) {
            Text("Received", fontSize = 12.sp, lineHeight = 17.sp, color = MaterialTheme.colorScheme.outline)
        }
    }
    Row(
        Modifier.fillMaxWidth().clickable(onClickLabel = "Open alert", onClick = onClick)
            .padding(horizontal = 20.dp).heightIn(min = 90.dp)
            .drawBehind {
                val center = Offset(dotX.toPx(), 13.dp.toPx() + 11.sp.toPx())
                drawCircle(tint, radius = 5.dp.toPx(), center = center)
                if (connected) {
                    val gap = 10.dp.toPx()
                    drawLine(line, center.copy(y = center.y + gap),
                        center.copy(y = center.y + size.height - gap), strokeWidth = 1.5.dp.toPx())
                }
            }
            .padding(top = 13.dp, bottom = 15.dp),
    ) {
        if (!stackTime) {
            Column(Modifier.width(dotX)) { timeAndLevel() }
        }
        Column(Modifier.weight(1f).padding(start = if (stackTime) 24.dp else 20.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)) {
            if (stackTime) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) { timeAndLevel() }
            }
            Text(alert.title, fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(alert.body, fontSize = 15.sp, lineHeight = 21.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
