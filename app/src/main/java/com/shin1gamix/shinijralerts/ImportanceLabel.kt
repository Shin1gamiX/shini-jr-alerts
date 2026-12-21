package com.shin1gamix.shinijralerts

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal fun urgentAccent(dark: Boolean): Color =
    if (dark) Color(0xFFFF383B) else Color(AlertImportance.URGENT.color)

@Composable
internal fun UrgentBadge(modifier: Modifier = Modifier) {
    val dark = isSystemInDarkTheme()
    val shape = RoundedCornerShape(6.dp)
    Text(
        text = AlertImportance.URGENT.label.uppercase(),
        modifier = modifier
            .background(if (dark) Color(0xFF2A1015) else Color(0xFFFFF0F0), shape)
            .border(1.5.dp, urgentAccent(dark), shape)
            .padding(horizontal = 5.dp, vertical = 3.dp),
        color = if (dark) Color(0xFFFF4949) else Color(0xFFCC0000),
        fontWeight = FontWeight.Bold,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.sp,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ImportanceLabel(
    importance: AlertImportance,
    modifier: Modifier = Modifier,
    prefix: String = "",
) {
    if (importance == AlertImportance.URGENT) {
        FlowRow(
            modifier = modifier,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (prefix.isNotEmpty()) {
                Text(prefix.trimEnd(), modifier = Modifier.align(Alignment.CenterVertically),
                    style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
            }
            UrgentBadge(Modifier.align(Alignment.CenterVertically))
        }
    } else {
        Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(10.dp).background(Color(importance.color), CircleShape))
            Text(prefix + importance.label, style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface)
        }
    }
}
