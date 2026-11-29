package com.example.notifications

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

enum class AnnouncementCategory(val wireValue: String, val badgeLabel: String) {
    UPDATE("UPDATE", "App Update"),
    ANNOUNCEMENT("ANNOUNCEMENT", "Notice"),
    ALERT("ALERT", "Important");

    companion object {
        fun fromWire(value: String?): AnnouncementCategory {
            return entries.firstOrNull { it.wireValue.equals(value?.trim(), ignoreCase = true) }
                ?: UPDATE
        }
    }
}

@Serializable
data class ZoyaAnnouncement(
    val id: String = "",
    val title: String = "",
    val message: String = "",
    val category: String = AnnouncementCategory.UPDATE.wireValue,
    @SerialName("author_uid") val authorUid: String = "",
    @SerialName("author_email") val authorEmail: String = "",
    @SerialName("created_at") val createdAt: String? = null
) {
    fun resolvedCategory(): AnnouncementCategory = AnnouncementCategory.fromWire(category)

    fun formattedDateLabel(): String {
        val raw = createdAt?.trim().orEmpty()
        if (raw.isEmpty()) return "Just now"
        val date = parseIsoTimestamp(raw) ?: return "Just now"
        return SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault()).format(date)
    }

    companion object {
        private fun parseIsoTimestamp(raw: String): Date? {
            // Normalize variable fractional seconds (e.g. .123456+00:00 -> .123Z) for API 24 compatibility
            val normalized = raw
                .replace(Regex("\\.(\\d{3})\\d+"), ".$1")
                .replace("+00:00", "Z")
            val patterns = listOf(
                "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                "yyyy-MM-dd'T'HH:mm:ss'Z'",
                "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
                "yyyy-MM-dd'T'HH:mm:ssXXX"
            )
            for (pattern in patterns) {
                try {
                    val sdf = SimpleDateFormat(pattern, Locale.US)
                    if (pattern.endsWith("'Z'")) {
                        sdf.timeZone = TimeZone.getTimeZone("UTC")
                    }
                    val parsed = sdf.parse(normalized)
                    if (parsed != null) return parsed
                } catch (_: Exception) {
                    // Try next format
                }
            }
            return null
        }
    }
}
