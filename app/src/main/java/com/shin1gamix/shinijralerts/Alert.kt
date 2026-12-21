package com.shin1gamix.shinijralerts

import java.net.URI
import java.net.URISyntaxException

enum class AlertImportance(val wireName: String, val label: String, val color: Int) {
    INFO("info", "Info", 0xFF1976D2.toInt()),
    LOW("low", "Low", 0xFF208455.toInt()),
    MEDIUM("medium", "Medium", 0xFFCA8100.toInt()),
    HIGH("high", "High", 0xFFD33541.toInt()),
    URGENT("urgent", "Urgent", 0xFFD51078.toInt());

    companion object {
        fun fromWireName(value: String?): AlertImportance =
            entries.firstOrNull { it.wireName == value } ?: MEDIUM
    }
}

data class Alert(
    val id: String,
    val title: String,
    val body: String,
    val link: String?,
    val receivedAt: Long,
    val importance: AlertImportance = AlertImportance.MEDIUM,
    val sentAt: Long? = null,
) {
    val timestamp: Long get() = sentAt ?: receivedAt

    // Missing or implausibly future timestamps must never trigger a remote alarm.
    fun canRingAt(now: Long): Boolean =
        importance == AlertImportance.URGENT && sentAt != null && sentAt > 0L &&
            now - sentAt in -30_000L until 120_000L

    companion object {
        private val idPattern = Regex("[A-Za-z0-9._-]{1,128}")

        fun fromData(data: Map<String, String>, receivedAt: Long, sentAt: Long? = null): Alert? {
            val id = data["id"]?.takeIf(idPattern::matches) ?: return null
            val title = data["title"]?.trim()?.takeIf { it.codePointCount(0, it.length) in 1..120 }
                ?: return null
            val body = data["body"]?.trim()?.takeIf { it.codePointCount(0, it.length) in 1..1000 }
                ?: return null
            val link = data["link"]
            if (link != null && !isSafeHttpsLink(link)) return null
            return Alert(
                id, title, body, link, receivedAt, AlertImportance.fromWireName(data["importance"]),
                sentAt = sentAt?.takeIf { it > 0L },
            )
        }
    }
}

fun isSafeHttpsLink(value: String): Boolean {
    if (value.codePointCount(0, value.length) !in 1..2048) return false
    val uri = try {
        URI(value)
    } catch (_: URISyntaxException) {
        return false
    }
    return uri.scheme.equals("https", ignoreCase = true) &&
        uri.host != null && uri.rawUserInfo == null &&
        (uri.port == -1 || uri.port in 1..65535)
}
