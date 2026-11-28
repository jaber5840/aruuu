package com.example.brain

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class BrainCategory(
    val wireValue: String,
    val label: String,
    val badgeLabel: String
) {
    LIKE("LIKE", "Posondo", "Posondo (Like)"),
    DISLIKE("DISLIKE", "Oposondo", "Oposondo (Dislike)"),
    MEMORY("MEMORY", "Memory", "Memory");

    companion object {
        fun fromWire(raw: String?): BrainCategory {
            return entries.firstOrNull { it.wireValue.equals(raw, ignoreCase = true) } ?: MEMORY
        }
    }
}

enum class BrainSource(
    val wireValue: String,
    val label: String
) {
    MANUAL("MANUAL", "Saved Manually"),
    VOICE("VOICE", "Zoya Remembered");

    companion object {
        fun fromWire(raw: String?): BrainSource {
            return entries.firstOrNull { it.wireValue.equals(raw, ignoreCase = true) } ?: MANUAL
        }
    }
}

@Keep
@IgnoreExtraProperties
data class BrainMemory(
    @DocumentId val id: String = "",
    val userId: String = "",
    val category: String = BrainCategory.LIKE.wireValue,
    val content: String = "",
    val source: String = BrainSource.MANUAL.wireValue,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun resolvedCategory(): BrainCategory = BrainCategory.fromWire(category)
    fun resolvedSource(): BrainSource = BrainSource.fromWire(source)
}
