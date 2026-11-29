package com.example.live

import android.content.Context
import android.media.AudioAttributes
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Base64
import android.util.Log
import com.example.tools.ToolExecutionEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.math.sqrt

internal class VertexExpressSessionRunner(
    private val context: Context,
    private val toolEngine: ToolExecutionEngine,
    private val zoyaState: MutableStateFlow<ZoyaState>,
    private val onLogMessage: (String) -> Unit,
    private val onEmotionDetected: (EmotionalTone) -> Unit
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    private var runnerScope: CoroutineScope? = null
    private val turnMutex = Mutex()
    private val historyLock = Any()
    private val conversationHistory = mutableListOf<JsonObject>()

    @Volatile
    private var active = false

    @Volatile
    private var apiKey: String = ""

    @Volatile
    private var systemPrompt: String = ""

    @Volatile
    private var toolsJson: JsonObject = buildJsonObject { }

    @Volatile
    private var currentPersonality: ZoyaPersonality = ZoyaPersonality.GIRLFRIEND

    @Volatile
    private var currentLanguage: ZoyaLanguage = ZoyaLanguage.BANGLISH

    @Volatile
    private var silenceWindowMs: Long = 850L

    @Volatile
    private var latestVisionJpeg: ByteArray? = null

    @Volatile
    private var latestVisionMs: Long = 0L

    @Volatile
    private var lastTtsDoneMs: Long = 0L

    // Audio turn accumulator (synchronized via audioLock)
    private val audioLock = Any()
    private val preRollBuffer = ByteArrayOutputStream()
    private val speechBuffer = ByteArrayOutputStream()
    private var speechActive = false
    private var lastVoiceMs = 0L

    // Android Text-to-Speech engine for Express mode spoken replies
    private var tts: TextToSpeech? = null
    @Volatile
    private var ttsReady = false

    fun start(
        apiKey: String,
        systemPrompt: String,
        toolsJson: JsonObject,
        personality: ZoyaPersonality,
        language: ZoyaLanguage,
        silenceMs: Long,
        greetingInstruction: String
    ) {
        stop()
        this.apiKey = apiKey
        this.systemPrompt = """
            $systemPrompt

            8. VOICE RESPONSE STYLE (EXPRESS MODE):
            - Keep spoken replies concise, warm, and natural (1 to 3 short sentences).
            - Use plain spoken words only without markdown formatting, asterisks, or bullet symbols.
        """.trimIndent()
        this.toolsJson = toolsJson
        this.currentPersonality = personality
        this.currentLanguage = language
        this.silenceWindowMs = silenceMs.coerceIn(380L, 650L)
        this.active = true
        this.runnerScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        synchronized(historyLock) {
            conversationHistory.clear()
        }
        resetAudioBuffers()
        initTts(personality, language)

        zoyaState.value = ZoyaState.LISTENING
        onLogMessage("Vertex Express Mode Connected (AQ.)")

        runnerScope?.launch {
            executePromptTurn(
                displayUserLog = null,
                userParts = listOf(buildJsonObject { put("text", greetingInstruction) }),
                historySummaryText = "Greeting requested"
            )
        }
    }

    fun stop() {
        active = false
        try {
            runnerScope?.cancel()
        } catch (_: Exception) {}
        runnerScope = null
        resetAudioBuffers()
        latestVisionJpeg = null
        latestVisionMs = 0L
        shutdownTts()
        if (zoyaState.value != ZoyaState.IDLE) {
            zoyaState.value = ZoyaState.IDLE
        }
    }

    fun interruptSpeech() {
        try {
            tts?.stop()
        } catch (_: Exception) {}
        if (active && zoyaState.value == ZoyaState.SPEAKING) {
            lastTtsDoneMs = System.currentTimeMillis()
            zoyaState.value = ZoyaState.LISTENING
        }
    }

    fun onVideoFrame(jpegBytes: ByteArray) {
        if (!active) return
        latestVisionJpeg = jpegBytes
        latestVisionMs = System.currentTimeMillis()
    }

    fun sendTextMessage(text: String) {
        if (!active || text.isBlank()) return
        val prefs = context.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE)
        val personality = ZoyaPersonality.fromKey(prefs.getString("personality_mode", null))
        val language = ZoyaLanguage.fromKey(prefs.getString("preferred_language", null))
        val detectedTone = EmotionalContextHandler.detectTone(text)
        onEmotionDetected(detectedTone)
        val enriched = EmotionalContextHandler.enrichTextTurnWithEmotionalContext(
            text, detectedTone, personality, language
        )
        val parts = mutableListOf<JsonObject>()
        parts.add(buildJsonObject { put("text", enriched) })
        attachFreshVisionFrameIfPresent(parts)

        runnerScope?.launch {
            executePromptTurn(
                displayUserLog = "You: $text",
                userParts = parts,
                historySummaryText = text
            )
        }
    }

    fun onAudioData(pcmData: ShortArray, length: Int) {
        if (!active) return
        val state = zoyaState.value
        val now = System.currentTimeMillis()
        if (state != ZoyaState.LISTENING || (now - lastTtsDoneMs) < 150L) {
            resetAudioBuffers()
            return
        }

        // Convert ShortArray to Little-Endian PCM bytes and check energy
        val byteArray = ByteArray(length * 2)
        var sumSq = 0.0
        for (i in 0 until length) {
            val s = pcmData[i]
            sumSq += s.toDouble() * s.toDouble()
            byteArray[i * 2] = (s.toInt() and 0x00FF).toByte()
            byteArray[i * 2 + 1] = (s.toInt() shr 8).toByte()
        }
        val rms = sqrt(sumSq / length.coerceAtLeast(1))

        var readyAudioToSend: ByteArray? = null
        synchronized(audioLock) {
            if (rms > 65.0) {
                if (!speechActive) {
                    speechActive = true
                    if (preRollBuffer.size() > 0) {
                        speechBuffer.write(preRollBuffer.toByteArray())
                        preRollBuffer.reset()
                    }
                }
                lastVoiceMs = now
                if (speechBuffer.size() < 480_000) {
                    speechBuffer.write(byteArray)
                } else {
                    readyAudioToSend = speechBuffer.toByteArray()
                    speechBuffer.reset()
                    speechActive = false
                }
            } else {
                if (speechActive) {
                    if (speechBuffer.size() < 480_000) {
                        speechBuffer.write(byteArray)
                    }
                    if ((now - lastVoiceMs) >= silenceWindowMs) {
                        val captured = speechBuffer.toByteArray()
                        speechBuffer.reset()
                        speechActive = false
                        // Send even crisp short commands (~250ms = 8000 bytes at 16kHz PCM16)
                        if (captured.size >= 8_000) {
                            readyAudioToSend = captured
                        }
                    }
                } else {
                    if (preRollBuffer.size() > 10_240) {
                        val existing = preRollBuffer.toByteArray()
                        val keepFrom = (existing.size - 5120).coerceAtLeast(0)
                        preRollBuffer.reset()
                        preRollBuffer.write(existing, keepFrom, existing.size - keepFrom)
                    }
                    preRollBuffer.write(byteArray)
                }
            }
        }

        val audioChunk = readyAudioToSend ?: return
        val wavBytes = wrapPcmAsWav(audioChunk)
        val wavBase64 = Base64.encodeToString(wavBytes, Base64.NO_WRAP)
        val parts = mutableListOf<JsonObject>()
        parts.add(
            buildJsonObject {
                put("text", "User spoke via microphone. Understand the spoken audio accurately, run any requested tool silently if needed, and reply naturally.")
            }
        )
        parts.add(
            buildJsonObject {
                putJsonObject("inlineData") {
                    put("mimeType", "audio/wav")
                    put("data", wavBase64)
                }
            }
        )
        attachFreshVisionFrameIfPresent(parts)

        runnerScope?.launch {
            executePromptTurn(
                displayUserLog = "You: [Voice message]",
                userParts = parts,
                historySummaryText = "[User spoke a voice message]"
            )
        }
    }

    private fun attachFreshVisionFrameIfPresent(parts: MutableList<JsonObject>) {
        val frame = latestVisionJpeg ?: return
        val ageMs = System.currentTimeMillis() - latestVisionMs
        if (ageMs <= 6000L) {
            parts.add(
                buildJsonObject {
                    putJsonObject("inlineData") {
                        put("mimeType", "image/jpeg")
                        put("data", Base64.encodeToString(frame, Base64.NO_WRAP))
                    }
                }
            )
        }
    }

    private suspend fun executePromptTurn(
        displayUserLog: String?,
        userParts: List<JsonObject>,
        historySummaryText: String
    ) {
        turnMutex.withLock {
            if (!active) return
            if (!displayUserLog.isNullOrBlank()) {
                onLogMessage(displayUserLog)
            }
            zoyaState.value = ZoyaState.THINKING

            val workingContents = mutableListOf<JsonObject>()
            synchronized(historyLock) {
                workingContents.addAll(conversationHistory.takeLast(12))
            }
            workingContents.add(
                buildJsonObject {
                    put("role", "user")
                    putJsonArray("parts") {
                        userParts.forEach { add(it) }
                    }
                }
            )

            var finalReplyText = ""
            var toolSteps = 0

            while (active && toolSteps < 5) {
                val responseResult = callExpressGenerateContent(workingContents)
                val responseJson = responseResult.getOrElse { err ->
                    Log.e("VertexExpress", "Express API call failed: ${err.message}")
                    onLogMessage("Vertex Express Error: ${err.message}")
                    if (active) {
                        zoyaState.value = ZoyaState.LISTENING
                    }
                    return
                }

                val candidateContent = responseJson["candidates"]
                    ?.jsonArray?.firstOrNull()
                    ?.jsonObject?.get("content")
                    ?.jsonObject

                val modelParts = candidateContent?.get("parts")?.jsonArray
                if (modelParts == null || modelParts.isEmpty()) {
                    break
                }

                // Preserve raw model turn (including functionCall parts) for tool chaining
                workingContents.add(candidateContent)

                val functionCalls = mutableListOf<JsonObject>()
                val textSegments = mutableListOf<String>()

                modelParts.forEach { el ->
                    val partObj = el.jsonObject
                    partObj["functionCall"]?.jsonObject?.let { fc ->
                        functionCalls.add(fc)
                    }
                    partObj["text"]?.jsonPrimitive?.content?.let { t ->
                        if (t.isNotBlank()) textSegments.add(t.trim())
                    }
                }

                if (functionCalls.isEmpty()) {
                    finalReplyText = textSegments.joinToString(" ").trim()
                    break
                }

                val responseParts = mutableListOf<JsonObject>()
                for (fc in functionCalls) {
                    val fnName = fc["name"]?.jsonPrimitive?.content ?: continue
                    val fnArgs = fc["args"]?.jsonObject ?: buildJsonObject { }
                    val toolResult = try {
                        toolEngine.execute(fnName, fnArgs)
                    } catch (e: Exception) {
                        "Error executing $fnName: ${e.message}"
                    }
                    responseParts.add(
                        buildJsonObject {
                            putJsonObject("functionResponse") {
                                put("name", fnName)
                                putJsonObject("response") {
                                    put("result", toolResult)
                                }
                            }
                        }
                    )
                }

                workingContents.add(
                    buildJsonObject {
                        put("role", "user")
                        putJsonArray("parts") {
                            responseParts.forEach { add(it) }
                        }
                    }
                )
                toolSteps += 1
            }

            if (!active) return

            val cleanReply = cleanTextForTts(finalReplyText)
            if (cleanReply.isNotEmpty()) {
                synchronized(historyLock) {
                    conversationHistory.add(
                        buildJsonObject {
                            put("role", "user")
                            putJsonArray("parts") {
                                add(buildJsonObject { put("text", historySummaryText) })
                            }
                        }
                    )
                    conversationHistory.add(
                        buildJsonObject {
                            put("role", "model")
                            putJsonArray("parts") {
                                add(buildJsonObject { put("text", cleanReply) })
                            }
                        }
                    )
                    while (conversationHistory.size > 16) {
                        conversationHistory.removeAt(0)
                    }
                }
                onLogMessage("Zoya: $cleanReply")
                speakResponse(cleanReply)
            } else {
                zoyaState.value = ZoyaState.LISTENING
            }
        }
    }

    private suspend fun callExpressGenerateContent(contents: List<JsonObject>): Result<JsonObject> =
        withContext(Dispatchers.IO) {
            val attempts = listOf(
                Triple("gemini-2.5-flash", true, true),
                Triple("gemini-2.5-flash", false, true),
                Triple("gemini-2.0-flash", false, true),
                Triple("gemini-2.0-flash", false, false)
            )
            var lastError: Throwable? = null
            for ((modelId, includeThinking, includeTools) in attempts) {
                val payload = buildJsonObject {
                    putJsonObject("systemInstruction") {
                        putJsonArray("parts") {
                            add(buildJsonObject { put("text", systemPrompt) })
                        }
                    }
                    putJsonArray("contents") {
                        contents.forEach { add(it) }
                    }
                    if (includeTools) {
                        putJsonArray("tools") {
                            add(toolsJson)
                        }
                    }
                    putJsonObject("generationConfig") {
                        put("temperature", 0.6)
                        put("maxOutputTokens", 160)
                        if (includeThinking) {
                            putJsonObject("thinkingConfig") {
                                put("thinkingBudget", 0)
                            }
                        }
                    }
                }

                val url = "https://aiplatform.googleapis.com/v1beta1/publishers/google/models/$modelId:generateContent"
                val req = Request.Builder()
                    .url(url)
                    .header("x-goog-api-key", apiKey)
                    .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .build()

                try {
                    httpClient.newCall(req).execute().use { resp ->
                        val body = resp.body?.string().orEmpty()
                        if (resp.isSuccessful) {
                            return@withContext Result.success(json.parseToJsonElement(body).jsonObject)
                        }
                        val errMsg = extractApiError(body) ?: "HTTP ${resp.code}"
                        lastError = IllegalStateException("($modelId) $errMsg")
                        // If auth rejected, don't waste retries across models
                        if (resp.code == 401 || resp.code == 403) {
                            return@withContext Result.failure(lastError!!)
                        }
                    }
                } catch (e: Exception) {
                    lastError = e
                }
            }
            Result.failure(lastError ?: IllegalStateException("Vertex Express request failed"))
        }

    private fun extractApiError(body: String): String? {
        return try {
            json.parseToJsonElement(body).jsonObject["error"]
                ?.jsonObject?.get("message")
                ?.jsonPrimitive?.content
        } catch (_: Exception) {
            null
        }
    }

    private fun initTts(personality: ZoyaPersonality, language: ZoyaLanguage) {
        shutdownTts()
        val appContext = context.applicationContext
        var createdEngine: TextToSpeech? = null
        createdEngine = TextToSpeech(appContext) { status ->
            val engineRef = createdEngine ?: tts ?: return@TextToSpeech
            if (status == TextToSpeech.SUCCESS) {
                val targetLocale = when (language) {
                    ZoyaLanguage.HINDI -> Locale("hi", "IN")
                    ZoyaLanguage.BANGLA -> Locale("bn", "BD")
                    ZoyaLanguage.BANGLISH, ZoyaLanguage.ENGLISH -> Locale("en", "IN")
                }
                val res = engineRef.setLanguage(targetLocale)
                if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                    if (language == ZoyaLanguage.BANGLA) {
                        val inRes = engineRef.setLanguage(Locale("bn", "IN"))
                        if (inRes == TextToSpeech.LANG_MISSING_DATA || inRes == TextToSpeech.LANG_NOT_SUPPORTED) {
                            engineRef.setLanguage(Locale("hi", "IN"))
                        }
                    } else {
                        engineRef.setLanguage(Locale.US)
                    }
                }
                try {
                    val bestVoice = engineRef.voices
                        ?.filter { !it.isNetworkConnectionRequired && it.locale.language == targetLocale.language }
                        ?.maxByOrNull { it.quality }
                    if (bestVoice != null) {
                        engineRef.voice = bestVoice
                    }
                } catch (_: Exception) {}
                engineRef.setSpeechRate(if (personality == ZoyaPersonality.PROFESSIONAL) 1.14f else 1.04f)
                engineRef.setPitch(1.06f)
                engineRef.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                engineRef.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        if (active) {
                            zoyaState.value = ZoyaState.SPEAKING
                        }
                    }

                    override fun onDone(utteranceId: String?) {
                        lastTtsDoneMs = System.currentTimeMillis()
                        if (active && zoyaState.value == ZoyaState.SPEAKING) {
                            zoyaState.value = ZoyaState.LISTENING
                        }
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        lastTtsDoneMs = System.currentTimeMillis()
                        if (active) {
                            zoyaState.value = ZoyaState.LISTENING
                        }
                    }
                })
                ttsReady = true
            } else {
                Log.w("VertexExpress", "TextToSpeech init failed with status=$status")
                ttsReady = false
            }
        }
        tts = createdEngine
    }

    private fun speakResponse(text: String) {
        val currentTts = tts
        if (!active || currentTts == null || !ttsReady) {
            lastTtsDoneMs = System.currentTimeMillis()
            if (active) zoyaState.value = ZoyaState.LISTENING
            return
        }
        zoyaState.value = ZoyaState.SPEAKING
        val utteranceId = UUID.randomUUID().toString()
        val params = Bundle()
        val result = currentTts.speak(text, TextToSpeech.QUEUE_FLUSH, params, utteranceId)
        if (result == TextToSpeech.ERROR) {
            lastTtsDoneMs = System.currentTimeMillis()
            if (active) zoyaState.value = ZoyaState.LISTENING
        }
    }

    private fun shutdownTts() {
        ttsReady = false
        try {
            tts?.stop()
            tts?.shutdown()
        } catch (_: Exception) {}
        tts = null
    }

    private fun resetAudioBuffers() {
        synchronized(audioLock) {
            preRollBuffer.reset()
            speechBuffer.reset()
            speechActive = false
            lastVoiceMs = 0L
        }
    }

    private fun cleanTextForTts(raw: String): String {
        return raw
            .replace(Regex("[*_`#]+"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun wrapPcmAsWav(pcmBytes: ByteArray, sampleRate: Int = 16000, channels: Int = 1, bitsPerSample: Int = 16): ByteArray {
        val byteRate = sampleRate * channels * bitsPerSample / 8
        val dataSize = pcmBytes.size
        val totalDataLen = dataSize + 36
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(totalDataLen)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16) // PCM chunk size
            putShort(1.toShort()) // Audio format = PCM
            putShort(channels.toShort())
            putInt(sampleRate)
            putInt(byteRate)
            putShort((channels * bitsPerSample / 8).toShort())
            putShort(bitsPerSample.toShort())
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(dataSize)
        }.array()
        return header + pcmBytes
    }
}
