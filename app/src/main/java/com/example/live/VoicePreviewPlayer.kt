package com.example.live

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Base64
import android.util.Log
import com.example.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

data class ZoyaVoiceOption(
    val label: String,
    val voiceName: String
)

object ZoyaVoices {
    val all: List<ZoyaVoiceOption> = listOf(
        ZoyaVoiceOption("Halki-phulki", "Aoede"),
        ZoyaVoiceOption("Damdaar", "Kore"),
        ZoyaVoiceOption("Jawaan", "Leda"),
        ZoyaVoiceOption("Chamakdaar", "Zephyr"),
        ZoyaVoiceOption("Josheeli", "Laomedeia"),
        ZoyaVoiceOption("Mulaayam", "Despina"),
        ZoyaVoiceOption("Saaf", "Erinome"),
        ZoyaVoiceOption("Befikar", "Callirrhoe"),
        ZoyaVoiceOption("Chamakdaar", "Autonoe"),
        ZoyaVoiceOption("Mature", "Gacrux"),
        ZoyaVoiceOption("Bebaak", "Pulcherrima"),
        ZoyaVoiceOption("Garmjoshi bhari", "Sulafat"),
        ZoyaVoiceOption("Komal", "Vindemiatrix")
    )
}

object VoicePreviewPlayer {
    private val json = Json { ignoreUnknownKeys = true }
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    private var activeSocket: WebSocket? = null
    private var activeTrack: AudioTrack? = null
    private var activeJob: Job? = null

    fun sanitizeApiKey(raw: String): String {
        return raw.trim()
            .removeSurrounding("\"")
            .removeSurrounding("'")
            .replace(Regex("\\s+"), "")
    }

    fun resolveApiKey(context: Context): String {
        val prefs = context.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE)
        val saved = sanitizeApiKey(prefs.getString("api_key", "") ?: "")
        if (saved.isNotEmpty()) return saved
        return sanitizeApiKey(BuildConfig.GEMINI_API_KEY).takeIf {
            it.isNotEmpty() && it != "MY_GEMINI_API_KEY" && it != "YOUR_API_KEY"
        } ?: ""
    }

    fun stopPreview() {
        try {
            activeJob?.cancel()
        } catch (_: Exception) {}
        activeJob = null
        try {
            activeSocket?.close(1000, "Stopped")
        } catch (_: Exception) {}
        activeSocket = null
        try {
            activeTrack?.stop()
            activeTrack?.release()
        } catch (_: Exception) {}
        activeTrack = null
    }

    fun previewVoice(
        context: Context,
        voiceName: String,
        onStarted: () -> Unit,
        onFinished: () -> Unit,
        onError: (String) -> Unit
    ) {
        stopPreview()
        val apiKey = resolveApiKey(context)
        if (apiKey.isEmpty()) {
            onError("Pehle Personal me Gemini API key save karo.")
            return
        }

        val finished = AtomicBoolean(false)
        fun finishOnce() {
            if (finished.compareAndSet(false, true)) {
                stopPreview()
                CoroutineScope(Dispatchers.Main).launch { onFinished() }
            }
        }

        fun errorOnce(msg: String) {
            if (finished.compareAndSet(false, true)) {
                stopPreview()
                CoroutineScope(Dispatchers.Main).launch { onError(msg) }
            }
        }

        try {
            val sampleRate = 24000
            val minBuf = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(if (minBuf > 0) minBuf * 4 else 16384)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
            track.play()
            activeTrack = track
        } catch (e: Exception) {
            errorOnce("Audio player error: ${e.message}")
            return
        }

        CoroutineScope(Dispatchers.Main).launch { onStarted() }

        val url = "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1alpha.GenerativeService.BidiGenerateContent?key=$apiKey"
        val request = Request.Builder().url(url).build()

        activeJob = CoroutineScope(Dispatchers.IO).launch {
            delay(16000)
            finishOnce()
        }

        activeSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                val setupMsg = buildJsonObject {
                    putJsonObject("setup") {
                        put("model", "models/gemini-2.5-flash-native-audio-latest")
                        putJsonObject("generationConfig") {
                            putJsonArray("responseModalities") { add("AUDIO") }
                            putJsonObject("speechConfig") {
                                putJsonObject("voiceConfig") {
                                    putJsonObject("prebuiltVoiceConfig") {
                                        put("voiceName", voiceName)
                                    }
                                }
                            }
                        }
                    }
                }
                webSocket.send(setupMsg.toString())
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                handleMessage(webSocket, text)
            }

            override fun onMessage(webSocket: WebSocket, bytes: okio.ByteString) {
                handleMessage(webSocket, bytes.utf8())
            }

            private fun handleMessage(ws: WebSocket, payload: String) {
                try {
                    val obj = json.parseToJsonElement(payload).jsonObject
                    if (obj.containsKey("setupComplete")) {
                        val promptMsg = buildJsonObject {
                            putJsonObject("clientContent") {
                                putJsonArray("turns") {
                                    add(buildJsonObject {
                                        put("role", "user")
                                        putJsonArray("parts") {
                                            add(buildJsonObject {
                                                put(
                                                    "text",
                                                    "Say warmly and briefly in one short sentence: Namaste! Main Zoya hoon, aapki dost."
                                                )
                                            })
                                        }
                                    })
                                }
                                put("turnComplete", true)
                            }
                        }
                        ws.send(promptMsg.toString())
                    }

                    val serverContent = obj["serverContent"]?.jsonObject
                    val parts = serverContent?.get("modelTurn")?.jsonObject?.get("parts")?.jsonArray
                    parts?.forEach { partEl ->
                        val dataBase64 = partEl.jsonObject["inlineData"]?.jsonObject?.get("data")?.jsonPrimitive?.content
                        if (!dataBase64.isNullOrEmpty()) {
                            val raw = Base64.decode(dataBase64, Base64.NO_WRAP)
                            activeTrack?.write(raw, 0, raw.size)
                        }
                    }

                    val turnComplete = serverContent?.get("turnComplete")?.jsonPrimitive?.booleanOrNull == true ||
                        serverContent?.get("turnComplete")?.jsonPrimitive?.content == "true"
                    if (turnComplete) {
                        CoroutineScope(Dispatchers.IO).launch {
                            delay(600)
                            finishOnce()
                        }
                    }
                } catch (e: Exception) {
                    Log.e("VoicePreviewPlayer", "Parse error", e)
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                errorOnce("Preview failed: ${t.localizedMessage ?: "Connection error"}")
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                finishOnce()
            }
        })
    }

    suspend fun testGeminiApiKey(apiKey: String): Result<String> = withContext(Dispatchers.IO) {
        val cleaned = sanitizeApiKey(apiKey)
        if (cleaned.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Pehle API key paste karo."))
        }
        if (cleaned.startsWith("AQ.")) {
            return@withContext Result.failure(
                IllegalArgumentException("Ye Vertex (AQ.) key hai — Google AI Studio se 'AIza...' wali key paste karo.")
            )
        }
        try {
            val req = Request.Builder()
                .url("https://generativelanguage.googleapis.com/v1beta/models?key=$cleaned")
                .header("x-goog-api-key", cleaned)
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    Result.success("Key bilkul sahi kaam kar rahi hai!")
                } else {
                    val bodyStr = resp.body?.string().orEmpty()
                    val apiMsg = try {
                        json.parseToJsonElement(bodyStr)
                            .jsonObject["error"]
                            ?.jsonObject?.get("message")
                            ?.jsonPrimitive?.content
                    } catch (_: Exception) {
                        null
                    }
                    val reason = when (resp.code) {
                        401 -> "Key unauthorized hai (HTTP 401). Google AI Studio se nayi 'AIza...' key banao."
                        403 -> "Key blocked ya restricted hai (HTTP 403): ${apiMsg ?: "Restrictions hatao"}"
                        400 -> "Key format galat hai (HTTP 400). Poori 'AIza...' key copy karo."
                        else -> "Key test fail (HTTP ${resp.code})${if (!apiMsg.isNullOrBlank()) ": $apiMsg" else ""}"
                    }
                    Result.failure(IllegalStateException(reason))
                }
            }
        } catch (e: Exception) {
            Result.failure(IllegalStateException("Network error: ${e.localizedMessage ?: "Check internet"}"))
        }
    }
}
