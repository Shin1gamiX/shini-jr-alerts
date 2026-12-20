package com.shin1gamix.shinijralerts

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

private val MonthYear = DateTimeFormatter.ofPattern("MMMM uuuu", Locale.ENGLISH)
private val ShortMonthYear = DateTimeFormatter.ofPattern("MMM uuuu", Locale.ENGLISH)
private val DateWithWeekday = DateTimeFormatter.ofPattern("EEEE, d MMM uuuu", Locale.ENGLISH)

@Composable
internal fun WeekNavigator(days: List<AlertDay>, active: LocalDate, onSelect: (AlertDay) -> Unit) {
    val byDate = remember(days) { days.associateBy { it.date } }
    val monday = active.with(DayOfWeek.MONDAY)
    val previous = days.firstOrNull { it.date < monday }
    val nextMonday = monday.plusWeeks(1)
    val next = days.lastOrNull { it.date >= nextMonday }
    var showDates by rememberSaveable { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val largeText = LocalDensity.current.fontScale > 1.25f
    val monthFormat = if (largeText) ShortMonthYear else MonthYear
    val nameStyle = if (largeText) TextStyle.NARROW else TextStyle.SHORT
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        color = colors.surfaceContainer, shape = RoundedCornerShape(22.dp),
    ) {
        Column(Modifier.padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f).clip(RoundedCornerShape(16.dp))
                        .clickable(onClickLabel = "Jump to date", role = Role.Button) { showDates = true }
                        .heightIn(min = 48.dp).padding(start = 15.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(monthFormat.format(active), modifier = Modifier.weight(1f, fill = false),
                        fontWeight = FontWeight.SemiBold, fontSize = 18.sp, lineHeight = 23.sp)
                    Chevron(90f, colors.primary)
                }
                WeekArrow("Previous week with alerts", previous, 180f, onSelect)
                WeekArrow("Next week with alerts", next, 0f, onSelect)
            }
            Row(Modifier.fillMaxWidth()) {
                for (offset in 0L..6L) {
                    val date = monday.plusDays(offset)
                    val day = byDate[date]
                    val isActive = date == active
                    val dayColor = when {
                        isActive -> colors.onPrimary
                        day == null -> colors.outline
                        else -> colors.onSurface
                    }
                    val count = alertCount(day?.alerts?.size ?: 0)
                    Box(
                        modifier = Modifier.weight(1f).clip(RoundedCornerShape(20.dp))
                            .clickable(enabled = day != null) { day?.let(onSelect) }
                            .clearAndSetSemantics {
                                contentDescription = "${DateWithWeekday.format(date)}, $count"
                                selected = isActive
                                role = Role.Button
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(if (largeText) .96f else .84f)
                                .background(if (isActive) colors.primary else Color.Transparent, CircleShape)
                                .padding(vertical = 9.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(date.dayOfWeek.getDisplayName(nameStyle, Locale.ENGLISH),
                                fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 17.sp,
                                color = if (isActive) dayColor else colors.outline)
                            Text(date.dayOfMonth.toString(), fontWeight = FontWeight.SemiBold,
                                fontSize = if (largeText) 16.sp else 19.sp, lineHeight = 25.sp, color = dayColor)
                            Box(Modifier.height(9.dp), contentAlignment = Alignment.Center) {
                                if (day != null) {
                                    Spacer(Modifier.size(4.dp).background(
                                        if (isActive) dayColor else colors.primary, CircleShape))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if (showDates) {
        JumpToDate(days, active, onDismiss = { showDates = false }) {
            showDates = false
            onSelect(it)
        }
    }
}

@Composable
private fun WeekArrow(label: String, destination: AlertDay?, rotation: Float, onSelect: (AlertDay) -> Unit) {
    IconButton(
        onClick = { destination?.let(onSelect) },
        enabled = destination != null,
        modifier = Modifier.semantics { contentDescription = label },
    ) {
        val color = MaterialTheme.colorScheme.primary
        Chevron(rotation, if (destination == null) color.copy(alpha = .4f) else color)
    }
}

@Composable
private fun Chevron(rotation: Float, color: Color) {
    Canvas(Modifier.size(16.dp).rotate(rotation)) {
        val tip = Offset(11.dp.toPx(), 8.dp.toPx())
        val stroke = 1.8.dp.toPx()
        drawLine(color, Offset(6.dp.toPx(), 3.dp.toPx()), tip, stroke, StrokeCap.Round)
        drawLine(color, Offset(6.dp.toPx(), 13.dp.toPx()), tip, stroke, StrokeCap.Round)
    }
}

@Composable
private fun JumpToDate(
    days: List<AlertDay>,
    active: LocalDate,
    onDismiss: () -> Unit,
    onSelect: (AlertDay) -> Unit,
) {
    val years = remember(days) { days.groupBy { it.date.year } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Jump to date") },
        text = {
            LazyColumn(Modifier.heightIn(max = 420.dp)) {
                years.forEach { (year, group) ->
                    item(key = "year:$year") {
                        Text(year.toString(), style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(vertical = 8.dp).semantics { heading() })
                    }
                    items(group, key = { it.date.toEpochDay() }) { day ->
                        val current = day.date == active
                        val colors = MaterialTheme.colorScheme
                        val textColor = if (current) colors.onPrimary else colors.onSurface
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                            .background(if (current) colors.primary else Color.Transparent)
                            .semantics { selected = current }
                            .clickable(role = Role.Button) { onSelect(day) }
                            .heightIn(min = 52.dp).padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(DateWithWeekday.format(day.date), modifier = Modifier.weight(1f),
                                color = textColor)
                            Text(day.alerts.size.toString(), modifier = Modifier.padding(start = 8.dp),
                                color = textColor)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}
