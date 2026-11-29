package com.example.notifications

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties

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

@Keep
@IgnoreExtraProperties
data class ZoyaAnnouncement(
    @DocumentId
    val id: String = "",
    val title: String = "",
    val message: String = "",
    val category: String = AnnouncementCategory.UPDATE.wireValue,
    val authorUid: String = "",
    val authorEmail: String = "",
    val createdAt: Timestamp? = null
) {
    fun resolvedCategory(): AnnouncementCategory = AnnouncementCategory.fromWire(category)
}
