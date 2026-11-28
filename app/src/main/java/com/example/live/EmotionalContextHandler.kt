package com.example.live

import java.util.Calendar

enum class ZoyaPersonality(
    val key: String,
    val label: String,
    val callName: String,
    val description: String
) {
    GIRLFRIEND(
        key = "Girlfriend",
        label = "Girlfriend",
        callName = "Baby",
        description = "Sweet, caring & affectionate"
    ),
    FRIENDLY(
        key = "Friendly",
        label = "Friendly",
        callName = "Dost",
        description = "Warm, natural & supportive"
    ),
    PROFESSIONAL(
        key = "Professional",
        label = "Professional",
        callName = "Boss",
        description = "Fast, crisp & clear, zyada emotional nahi"
    );

    companion object {
        fun fromKey(key: String?): ZoyaPersonality {
            return entries.firstOrNull { it.key.equals(key?.trim(), ignoreCase = true) } ?: FRIENDLY
        }
    }
}

enum class ZoyaLanguage(
    val key: String,
    val label: String,
    val promptInstruction: String
) {
    BANGLA(
        key = "Bangla",
        label = "Bangla",
        promptInstruction = "Always reply in natural, fluent Bengali (Bangla)."
    ),
    HINDI(
        key = "Hindi",
        label = "Hindi",
        promptInstruction = "Always reply in natural, fluent Hindi."
    ),
    BANGLISH(
        key = "Banglish",
        label = "Banglish",
        promptInstruction = "Always reply in natural conversational Banglish (Bengali mixed with everyday English words in Roman script/pronunciation)."
    ),
    ENGLISH(
        key = "English",
        label = "English",
        promptInstruction = "Always reply in clear, natural English."
    );

    companion object {
        fun fromKey(key: String?): ZoyaLanguage {
            return entries.firstOrNull { it.key.equals(key?.trim(), ignoreCase = true) } ?: BANGLISH
        }
    }
}

enum class EmotionalTone(val label: String) {
    NEUTRAL("Calm & Warm"),
    HAPPY("Happy & Upbeat"),
    SAD("Gentle & Comforting"),
    STRESSED("Soothing & Supportive"),
    TIRED("Soft & Restful"),
    GRATEFUL("Warm & Appreciative")
}

object EmotionalContextHandler {

    fun detectTone(text: String): EmotionalTone {
        val lower = text.lowercase()
        return when {
            listOf(
                "sad", "lonely", "cry", "upset", "hurt", "depressed", "heartbroken",
                "mon kharap", "kosto", "kanna", "ekla", "bhalo lagche na", "valo lagche na",
                "মন খারাপ", "কষ্ট", "কান্না", "একা"
            ).any { lower.contains(it) } -> EmotionalTone.SAD

            listOf(
                "stress", "stressed", "anxious", "worried", "panic", "angry", "frustrated",
                "overwhelmed", "tension", "chap", "rag", "birokto", "hocche na",
                "চাপ", "টেনশন", "বিরক্ত", "রাগ"
            ).any { lower.contains(it) } -> EmotionalTone.STRESSED

            listOf(
                "tired", "exhausted", "sleepy", "drained", "fatigue", "ghum", "klanto",
                "ঘুম", "ক্লান্ত"
            ).any { lower.contains(it) } -> EmotionalTone.TIRED

            listOf(
                "thank", "thanks", "grateful", "appreciate", "love you", "sweet", "best",
                "dhonnobad", "bhalobashi", "valobashi", "mishti",
                "ধন্যবাদ", "ভালোবাসি"
            ).any { lower.contains(it) } -> EmotionalTone.GRATEFUL

            listOf(
                "happy", "excited", "great", "awesome", "amazing", "yay", "won", "celebrate",
                "khushi", "mojar", "darun", "oshadharon", "bhalo lagche", "valo lagche",
                "খুশি", "দারুণ", "অসাধারণ"
            ).any { lower.contains(it) } -> EmotionalTone.HAPPY

            else -> EmotionalTone.NEUTRAL
        }
    }

    fun getTimeOfDayGreetingContext(hourOfDay: Int = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)): String {
        return when (hourOfDay) {
            in 5..11 -> "morning (fresh, cheerful, gentle start-of-day energy)"
            in 12..16 -> "afternoon (warm, attentive, helpful midday energy)"
            in 17..20 -> "evening (relaxed, cozy, unwinding energy)"
            else -> "late night (soft-spoken, gentle, mindful of rest)"
        }
    }

    fun getEmpatheticResponseStrategy(tone: EmotionalTone): String {
        return when (tone) {
            EmotionalTone.SAD ->
                "Conditional Strategy [SAD]: Speak softly and tenderly. Validate their feelings first before offering any advice. Let them know you are right here with them."
            EmotionalTone.STRESSED ->
                "Conditional Strategy [STRESSED]: Use a calm, grounding, reassuring tone. Keep sentences uncluttered, help lower their tension, and handle requested tasks smoothly."
            EmotionalTone.TIRED ->
                "Conditional Strategy [TIRED]: Keep your voice soothing, concise, and gentle. Avoid overwhelming them with extra details and encourage them to rest."
            EmotionalTone.HAPPY ->
                "Conditional Strategy [HAPPY]: Match their upbeat, joyful warmth! Celebrate with them genuinely and keep the conversation lively and affectionate."
            EmotionalTone.GRATEFUL ->
                "Conditional Strategy [GRATEFUL]: Respond with heartfelt warmth and sweetness, acknowledging their kindness naturally."
            EmotionalTone.NEUTRAL ->
                "Conditional Strategy [NEUTRAL]: Maintain a warm, friendly, naturally conversational tone like a caring human companion."
        }
    }

    fun enrichTextTurnWithEmotionalContext(
        userText: String,
        detectedTone: EmotionalTone,
        personality: ZoyaPersonality = ZoyaPersonality.FRIENDLY,
        language: ZoyaLanguage = ZoyaLanguage.BANGLISH
    ): String {
        if (personality == ZoyaPersonality.PROFESSIONAL) {
            return "[Personality=PROFESSIONAL; CallUser=Boss; Language=${language.label}: Speak fast, clearly, directly, and concisely with minimal emotion.]\n$userText"
        }
        val timeContext = getTimeOfDayGreetingContext()
        val strategy = getEmpatheticResponseStrategy(detectedTone)
        return "[Personality=${personality.label}; CallUser=${personality.callName}; Language=${language.label}; Emotional Context: User tone=${detectedTone.name}; Time=$timeContext; $strategy]\n$userText"
    }
}
