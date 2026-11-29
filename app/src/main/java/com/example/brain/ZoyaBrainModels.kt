package com.example.brain

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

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
            return entries.firstOrNull { it.wireValue.equals(raw?.trim(), ignoreCase = true) } ?: MEMORY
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
            return entries.firstOrNull { it.wireValue.equals(raw?.trim(), ignoreCase = true) } ?: MANUAL
        }
    }
}

@Serializable
data class BrainMemory(
    val id: String = "",
    @SerialName("user_id") val userId: String = "",
    val category: String = BrainCategory.LIKE.wireValue,
    val content: String = "",
    val source: String = BrainSource.MANUAL.wireValue,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null
) {
    fun resolvedCategory(): BrainCategory = BrainCategory.fromWire(category)
    fun resolvedSource(): BrainSource = BrainSource.fromWire(source)
}
