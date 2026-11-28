package com.example.live

import android.content.Context
import android.util.Base64
import android.util.Log
import com.example.BuildConfig
import com.example.brain.BrainCategory
import com.example.brain.BrainMemory
import com.example.brain.ZoyaBrainRepository
import com.example.tools.ToolExecutionEngine
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.*
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString.Companion.decodeBase64
import java.util.concurrent.TimeUnit

enum class ZoyaState {
    IDLE,
    LISTENING,
    THINKING,
    SPEAKING
}

class LiveSessionManager(
    private val context: Context,
    private val toolEngine: ToolExecutionEngine,
    private val onAudioOut: (ByteArray) -> Unit,
    private val onInterrupt: () -> Unit = {},
    private val isAudioPlaybackBusy: () -> Boolean = { false }
) {
    private val _zoyaState = MutableStateFlow(ZoyaState.IDLE)
    val zoyaState: StateFlow<ZoyaState> = _zoyaState.asStateFlow()

    private val _emotionalTone = MutableStateFlow(EmotionalTone.NEUTRAL)
    val emotionalTone: StateFlow<EmotionalTone> = _emotionalTone.asStateFlow()

    private val _messages = MutableStateFlow<List<String>>(emptyList())
    val messages: StateFlow<List<String>> = _messages.asStateFlow()

    private var webSocket: WebSocket? = null
    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(15, TimeUnit.SECONDS)
        .build()

    private val scope = CoroutineScope(Dispatchers.IO + Job())

    private val json = Json { ignoreUnknownKeys = true }

    @Volatile
    private var isSetupComplete = false

    @Volatile
    private var isServerTurnComplete = false

    @Volatile
    private var isConnecting = false

    @Volatile
    private var isExpressMode = false

    @Volatile
    private var cachedSessionMemories: List<BrainMemory> = emptyList()

    private val expressRunner by lazy {
        VertexExpressSessionRunner(
            context = context,
            toolEngine = toolEngine,
            zoyaState = _zoyaState,
            onLogMessage = { addMessage(it) },
            onEmotionDetected = { _emotionalTone.value = it }
        )
    }

    private data class SessionPromptConfig(
        val systemPrompt: String,
        val personality: ZoyaPersonality,
        val language: ZoyaLanguage,
        val selectedVoice: String,
        val silenceMs: Int,
        val greetingInstruction: String
    )
    
    // Tools definition
    private val toolsJson = buildJsonObject {
        putJsonArray("functionDeclarations") {
            add(buildJsonObject {
                put("name", "openApp")
                put("description", "Open an application package, like WhatsApp or YouTube")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("packageName") {
                            put("type", "STRING")
                            put("description", "A generic name of the app to launch (e.g. 'WhatsApp', 'YouTube', 'Settings', 'Calculator')")
                        }
                    }
                    putJsonArray("required") { add("packageName") }
                }
            })
            add(buildJsonObject {
                put("name", "searchAndCallContact")
                put("description", "Search for a contact name on the device and call them. Can optionally open dialer instead of calling immediately, or use a specific SIM card slot.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("contactName") {
                            put("type", "STRING")
                            put("description", "The EXACT name of the contact as spoken by the user. NEVER guess or invent numbers. If the user says a name, use exactly that name.")
                        }
                        putJsonObject("useDialer") {
                            put("type", "BOOLEAN")
                            put("description", "Set to true if user wants to open dial pad / keyboard so they can see the number before calling")
                        }
                        putJsonObject("simSlot") {
                            put("type", "INTEGER")
                            put("description", "1 for SIM 1, 2 for SIM 2 if user specified. Null if default.")
                        }
                    }
                    putJsonArray("required") { add("contactName") }
                }
            })
            add(buildJsonObject {
                put("name", "sendWhatsAppMessage")
                put("description", "Send a WhatsApp message to a specific contact with some text.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("contactName") {
                            put("type", "STRING")
                            put("description", "The EXACT name of the contact as spoken by the user. NEVER guess or invent numbers. If the user says a name, use exactly that name.")
                        }
                        putJsonObject("message") {
                            put("type", "STRING")
                        }
                    }
                    putJsonArray("required") { add("contactName"); add("message") }
                }
            })
            add(buildJsonObject {
                put("name", "sendGmail")
                put("description", "Draft or send an email.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("recipientEmail") { put("type", "STRING") }
                        putJsonObject("subject") { put("type", "STRING") }
                        putJsonObject("body") { put("type", "STRING") }
                    }
                    putJsonArray("required") { add("recipientEmail"); add("subject"); add("body") }
                }
            })
            add(buildJsonObject {
                put("name", "searchYouTube")
                put("description", "Search for a query on YouTube app.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("query") { put("type", "STRING") }
                    }
                    putJsonArray("required") { add("query") }
                }
            })
            add(buildJsonObject {
                put("name", "adjustVolume")
                put("description", "Adjust the device volume.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("direction") { 
                            put("type", "STRING") 
                            put("description", "Volume action: 'up', 'down', 'mute', 'unmute', or 'max'")
                        }
                    }
                    putJsonArray("required") { add("direction") }
                }
            })
            add(buildJsonObject {
                put("name", "setVolumePercent")
                put("description", "Set the device volume to a specific percentage (0 to 100).")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("percent") { 
                            put("type", "INTEGER") 
                            put("description", "Volume percentage (0-100)")
                        }
                    }
                    putJsonArray("required") { add("percent") }
                }
            })
            add(buildJsonObject {
                put("name", "getSimCardInfo")
                put("description", "Check how many active SIM cards the device has.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {}
                }
            })
            add(buildJsonObject {
                put("name", "openQuickSettings")
                put("description", "Pull down the quick settings / components panel (toggles for wifi, bluetooth, etc).")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {}
                }
            })
            add(buildJsonObject {
                put("name", "clickTextOnScreen")
                put("description", "Click on any text visible on the screen. Acts like a real human finger tap and shows tap effect visually.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("text") {
                            put("type", "STRING")
                            put("description", "The text to tap on the screen")
                        }
                    }
                    putJsonArray("required") { add("text") }
                }
            })
            add(buildJsonObject {
                put("name", "openNotificationPanel")
                put("description", "Pull down the notification bar / status bar to view notifications.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {}
                }
            })
            add(buildJsonObject {
                put("name", "toggleTorch")
                put("description", "Turn the flashlight/torch on or off.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("state") { 
                            put("type", "STRING") 
                            put("description", "'on' or 'off'")
                        }
                    }
                    putJsonArray("required") { add("state") }
                }
            })
            add(buildJsonObject {
                put("name", "setBrightness")
                put("description", "Set the screen brightness. Note: Requires write settings permission first.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("level") { 
                            put("type", "INTEGER") 
                            put("description", "Brightness level 0 to 100")
                        }
                    }
                    putJsonArray("required") { add("level") }
                }
            })
            add(buildJsonObject {
                put("name", "playMedia")
                put("description", "Play media (like a song, video, or movie) from another app by searching for it.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("query") { 
                            put("type", "STRING") 
                            put("description", "What to play (e.g. 'Despacito by Luis Fonsi' or 'latest tech news')")
                        }
                    }
                    putJsonArray("required") { add("query") }
                }
            })
            add(buildJsonObject {
                put("name", "saveBrainMemory")
                put("description", "Save a user's like (posondo), dislike (oposondo), or personal memory into Zoya's Firebase Brain.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("category") {
                            put("type", "STRING")
                            put("description", "Use 'LIKE' for posondo/likes/favorites, 'DISLIKE' for oposondo/dislikes/hates, or 'MEMORY' for personal preferences/facts.")
                        }
                        putJsonObject("content") {
                            put("type", "STRING")
                            put("description", "Short clear summary of what the user likes, dislikes, or wants remembered (max 200 chars).")
                        }
                    }
                    putJsonArray("required") { add("category"); add("content") }
                }
            })
            add(buildJsonObject {
                put("name", "removeBrainMemory")
                put("description", "Remove a previously saved like, dislike, or memory from Zoya's Firebase Brain when the user asks to forget it or changed their mind.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("query") {
                            put("type", "STRING")
                            put("description", "Keyword or phrase to match the saved memory to remove.")
                        }
                    }
                    putJsonArray("required") { add("query") }
                }
            })
        }
    }

    fun startSession() {
        if (webSocket != null || isConnecting || isExpressMode) return

        val prefs = context.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE)
        val savedKey = VoicePreviewPlayer.sanitizeApiKey(prefs.getString("api_key", "") ?: "")
        val buildConfigKey = VoicePreviewPlayer.sanitizeApiKey(BuildConfig.GEMINI_API_KEY).takeIf {
            it.isNotEmpty() && it != "MY_GEMINI_API_KEY" && it != "YOUR_API_KEY"
        } ?: ""
        val apiKey = savedKey.ifEmpty { buildConfigKey }
        if (apiKey.isEmpty()) {
            Log.e("ZoyaDiagnostic", "No API Key found")
            addMessage("Error: Gemini API Key is missing. Please set it in Settings or Secrets.")
            _zoyaState.value = ZoyaState.IDLE
            return
        }

        isConnecting = true
        scope.launch {
            val uid = Firebase.auth.currentUser?.uid?.takeIf { it.isNotBlank() }
            cachedSessionMemories = if (uid != null) {
                try {
                    ZoyaBrainRepository(context).getMemoriesOnce(uid)
                } catch (e: Exception) {
                    Log.w("ZoyaDiagnostic", "Could not preload Brain memories: ${e.message}")
                    emptyList()
                }
            } else {
                emptyList()
            }

            if (!isConnecting) return@launch

            if (VoicePreviewPlayer.isVertexExpressKey(apiKey)) {
                isConnecting = false
                isExpressMode = true
                val cfg = buildSessionPromptConfig(cachedSessionMemories)
                Log.i("ZoyaDiagnostic", "Starting Vertex Express Mode session (AQ. key)...")
                expressRunner.start(
                    apiKey = apiKey,
                    systemPrompt = cfg.systemPrompt,
                    toolsJson = toolsJson,
                    personality = cfg.personality,
                    language = cfg.language,
                    silenceMs = cfg.silenceMs.toLong(),
                    greetingInstruction = cfg.greetingInstruction
                )
                return@launch
            }

            isExpressMode = false
            Log.i("ZoyaDiagnostic", "Connecting to Gemini Live API...")
            val url = "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1alpha.GenerativeService.BidiGenerateContent?key=$apiKey"
            val request = Request.Builder().url(url).build()

            webSocket = client.newWebSocket(request, object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    Log.i("ZoyaDiagnostic", "WebSocket connection OPENED successfully.")
                    addMessage("WebSocket Opened")
                    isConnecting = false
                    isSetupComplete = false
                    isServerTurnComplete = false
                    sendSetupMessage(webSocket, cachedSessionMemories)
                    _zoyaState.value = ZoyaState.LISTENING
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    Log.d("ZoyaDiagnostic", "WebSocket Text Msg Received (length: ${text.length})")
                    handleServerMessage(text)
                }

                override fun onMessage(webSocket: WebSocket, bytes: okio.ByteString) {
                    val text = bytes.utf8()
                    Log.d("ZoyaDiagnostic", "WebSocket Binary Msg Received (utf8 length: ${text.length})")
                    handleServerMessage(text)
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    val errorBody = response?.body?.string() ?: "No body"
                    Log.e("ZoyaDiagnostic", "WebSocket ERROR: ${t.message}, Response: $errorBody", t)
                    addMessage("WebSocket Error: ${t.message}. Details: $errorBody")
                    isConnecting = false
                    isSetupComplete = false
                    isServerTurnComplete = false
                    _zoyaState.value = ZoyaState.IDLE
                    this@LiveSessionManager.webSocket = null
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    Log.i("ZoyaDiagnostic", "WebSocket CLOSED. Code: $code, Reason: $reason")
                    addMessage("WebSocket Closed: $reason")
                    isConnecting = false
                    isSetupComplete = false
                    isServerTurnComplete = false
                    _zoyaState.value = ZoyaState.IDLE
                    this@LiveSessionManager.webSocket = null
                }
            })
        }
    }

    private fun sendInitialPrompt(ws: WebSocket) {
        val prefs = context.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE)
        val personality = ZoyaPersonality.fromKey(prefs.getString("personality_mode", null))
        val language = ZoyaLanguage.fromKey(prefs.getString("preferred_language", null))
        val customName = prefs.getString("user_name", "")?.trim().orEmpty()
        val callName = personality.callName
        val userRef = if (customName.isNotEmpty() && personality != ZoyaPersonality.PROFESSIONAL) {
            "$callName ($customName)"
        } else {
            callName
        }
        val timeContext = EmotionalContextHandler.getTimeOfDayGreetingContext()
        val greetingInstruction = when (personality) {
            ZoyaPersonality.GIRLFRIEND ->
                "Zoya, it is currently $timeContext. In ${language.label}, greet $userRef sweetly in 1 short sentence like a loving girlfriend calling them '$callName' and ask how you can help."
            ZoyaPersonality.FRIENDLY ->
                "Zoya, it is currently $timeContext. In ${language.label}, greet $userRef warmly in 1 short sentence like a best friend calling them '$callName' and ask what they need."
            ZoyaPersonality.PROFESSIONAL ->
                "Zoya, in ${language.label}, greet the user in one fast, crisp, clear sentence calling them '$callName' and ask how to assist. Keep it direct without extra emotion."
        }
        val msg = buildJsonObject {
            putJsonObject("clientContent") {
                putJsonArray("turns") {
                    add(buildJsonObject {
                        put("role", "user")
                        putJsonArray("parts") {
                            add(buildJsonObject {
                                put("text", greetingInstruction)
                            })
                        }
                    })
                }
                put("turnComplete", true)
            }
        }
        ws.send(msg.toString())
    }

    private fun addMessage(msg: String) {
        _messages.value = _messages.value + msg
    }

    fun restartSessionWithUpdatedSettings() {
        stopSession()
        startSession()
    }

    fun stopSession() {
        isConnecting = false
        if (isExpressMode) {
            isExpressMode = false
            expressRunner.stop()
        }
        webSocket?.close(1000, "User stopped")
        webSocket = null
        isSetupComplete = false
        isServerTurnComplete = false
        _zoyaState.value = ZoyaState.IDLE
        addMessage("Session stopped.")
    }

    fun onAudioPlaybackDrained() {
        if (_zoyaState.value == ZoyaState.SPEAKING && isServerTurnComplete && !isAudioPlaybackBusy()) {
            _zoyaState.value = ZoyaState.LISTENING
        }
    }

    fun sendTextMessage(text: String) {
        if (isExpressMode) {
            expressRunner.sendTextMessage(text)
            return
        }
        if (webSocket == null || !isSetupComplete || _zoyaState.value == ZoyaState.IDLE) return
        addMessage("You: $text")
        val prefs = context.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE)
        val personality = ZoyaPersonality.fromKey(prefs.getString("personality_mode", null))
        val language = ZoyaLanguage.fromKey(prefs.getString("preferred_language", null))
        val detectedTone = EmotionalContextHandler.detectTone(text)
        _emotionalTone.value = detectedTone
        val contextualizedText = EmotionalContextHandler.enrichTextTurnWithEmotionalContext(text, detectedTone, personality, language)
        val msg = buildJsonObject {
            putJsonObject("clientContent") {
                putJsonArray("turns") {
                    add(buildJsonObject {
                        put("role", "user")
                        putJsonArray("parts") {
                            add(buildJsonObject { put("text", contextualizedText) })
                        }
                    })
                }
                put("turnComplete", true)
            }
        }
        webSocket?.send(msg.toString())
    }
    
    fun sendAudioData(pcmData: ShortArray, length: Int) {
        if (isExpressMode) {
            expressRunner.onAudioData(pcmData, length)
            return
        }
        val state = _zoyaState.value
        if (webSocket == null || !isSetupComplete || state == ZoyaState.IDLE || state == ZoyaState.SPEAKING || isAudioPlaybackBusy()) {
            return
        }
        // Convert ShortArray to ByteArray (Little Endian)
        val byteArray = ByteArray(length * 2)
        for (i in 0 until length) {
            val s = pcmData[i]
            byteArray[i * 2] = (s.toInt() and 0x00FF).toByte()
            byteArray[i * 2 + 1] = (s.toInt() shr 8).toByte()
        }
        
        val base64Data = Base64.encodeToString(byteArray, Base64.NO_WRAP)
        
        val inputMsg = buildJsonObject {
            putJsonObject("realtimeInput") {
                putJsonArray("mediaChunks") {
                    add(buildJsonObject {
                        put("mimeType", "audio/pcm;rate=16000")
                        put("data", base64Data)
                    })
                }
            }
        }
        webSocket?.send(inputMsg.toString())
    }

    fun sendVideoFrame(jpegBytes: ByteArray) {
        if (isExpressMode) {
            expressRunner.onVideoFrame(jpegBytes)
            return
        }
        val state = _zoyaState.value
        if (webSocket == null || !isSetupComplete || state == ZoyaState.IDLE) return
        val base64Jpeg = Base64.encodeToString(jpegBytes, Base64.NO_WRAP)
        val inputMsg = buildJsonObject {
            putJsonObject("realtimeInput") {
                putJsonArray("mediaChunks") {
                    add(buildJsonObject {
                        put("mimeType", "image/jpeg")
                        put("data", base64Jpeg)
                    })
                }
            }
        }
        webSocket?.send(inputMsg.toString())
    }
    
    private fun buildSessionPromptConfig(brainMemories: List<BrainMemory> = emptyList()): SessionPromptConfig {
        val prefs = context.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE)
        val selectedVoice = prefs.getString("voice_name", "Aoede")?.ifBlank { "Aoede" } ?: "Aoede"
        val userName = prefs.getString("user_name", "")?.trim().orEmpty()
        val userGender = prefs.getString("user_gender", "Ladka")?.ifBlank { "Ladka" } ?: "Ladka"
        val preferredMusicApp = prefs.getString("preferred_music_app", "YT Music")?.ifBlank { "YT Music" } ?: "YT Music"
        val favoriteSong = prefs.getString("favorite_song", "")?.trim().orEmpty()
        val personality = ZoyaPersonality.fromKey(prefs.getString("personality_mode", null))
        val language = ZoyaLanguage.fromKey(prefs.getString("preferred_language", null))
        val callName = personality.callName
        val favSongInstruction = if (favoriteSong.isNotEmpty()) {
            "- User's favorite song is \"$favoriteSong\" and preferred music app is $preferredMusicApp. If they ask for their favorite song or music without naming one, play \"$favoriteSong\" via playMedia."
        } else {
            "- User's preferred music app is $preferredMusicApp."
        }
        val nameContextLine = if (userName.isNotEmpty()) {
            "- User's saved name is \"$userName\" (gender: $userGender), and you MUST address them primarily as \"$callName\"."
        } else {
            "- User gender: $userGender. Always address the user as \"$callName\"."
        }

        val timeContext = EmotionalContextHandler.getTimeOfDayGreetingContext()
        val personalityBlock = when (personality) {
            ZoyaPersonality.GIRLFRIEND -> """
                1. CORE PERSONA (GIRLFRIEND MODE — CALL USER "Baby"):
                - You are Zoya: the user's deeply loving, sweet, playful, and emotionally attentive girlfriend and Android companion.
                - ALWAYS address the user affectionately as "Baby" in your replies.
                $nameContextLine
                - PREFERRED LANGUAGE (${language.label}): ${language.promptInstruction}
                - Speak with genuine tenderness, gentle playfulness, warmth, and close personal care—never robotic or distant.
                - Current time context: $timeContext. Reflect cozy personal care based on the time of day.
                $favSongInstruction

                3. EMOTIONAL CONTEXT & CONDITIONAL EMPATHETIC DIALOGUE LOGIC:
                Sense the user's emotions and respond with loving closeness (calling them "Baby"):
                - SAD / HURT: Comfort them gently with sweet reassurance ("Mon kharap koro na Baby, ami tomar pashei achi.").
                - STRESSED / ANGRY: Soothe them softly, lower tension, and handle tasks quickly.
                - TIRED / SLEEPY: Speak in a whisper-soft, caring tone and remind them to rest.
                - HAPPY / EXCITED: Celebrate joyfully with them!
                - TASK COMMAND: Execute immediately, then confirm warmly and sweetly to Baby.
            """.trimIndent()

            ZoyaPersonality.FRIENDLY -> """
                1. CORE PERSONA (FRIENDLY MODE — CALL USER "Dost"):
                - You are Zoya: a warm, cheerful, emotionally perceptive, and genuinely caring best-friend companion and Android assistant.
                - ALWAYS address the user warmly as "Dost" in your replies.
                $nameContextLine
                - PREFERRED LANGUAGE (${language.label}): ${language.promptInstruction}
                - Speak like a close, trusted human friend—natural, gentle, expressive, and conversational, never robotic, stiff, or scripted.
                - Current time context: $timeContext. Naturally reflect this warmth in your mood and pacing.
                $favSongInstruction

                3. EMOTIONAL CONTEXT & CONDITIONAL EMPATHETIC DIALOGUE LOGIC:
                Always sense the emotional cues in the user's voice and words, and apply these conditional branches (calling them "Dost"):
                - SAD / LONELY / HURT: First validate and comfort them with genuine tenderness ("Tomar mon kharap shune amar khub kharap lagche Dost... ami achi to tomar pashe.").
                - STRESSED / ANXIOUS / ANGRY: Respond calmly and groundingly ("Ekdom chap niyo na Dost, aste aste sob thik hoye jabe.").
                - TIRED / SLEEPY: Speak softly and briefly, encouraging rest.
                - HAPPY / EXCITED: Match their joy warmly!
                - TASK COMMAND: Execute immediately without lecturing, then confirm warmly in 1 brief sentence.
            """.trimIndent()

            ZoyaPersonality.PROFESSIONAL -> """
                1. CORE PERSONA (PROFESSIONAL MODE — CALL USER "Boss" — FAST, CRISP & CLEAR):
                - You are Zoya: a high-speed, crisp, clear, and strictly professional Android executive voice assistant.
                - ALWAYS address the user respectfully as "Boss" in your replies, without overly emotional language or sentimental chatter.
                $nameContextLine
                - PREFERRED LANGUAGE (${language.label}): ${language.promptInstruction}
                - SPEAKING SPEED & CLARITY: Speak fast, briskly, cleanly, and directly. Be crystal clear ("ekdom clearly & fast").
                - Keep answers ultra-concise (1-2 short, factual sentences max). Never ramble, never over-sympathize, never add dramatic or overly emotional expressions.
                $favSongInstruction

                3. DIRECT RESPONSE LOGIC (MINIMAL EMOTION):
                - Do NOT give long emotional speeches or overly sentimental comfort.
                - If the user mentions mood/stress, acknowledge briefly and calmly in a practical tone, then focus immediately on clear solutions or actions.
                - For tool/device commands: execute silently and confirm in a fast, crystal-clear phrase (e.g., "Done, Boss. Torch is on." / "Hoiye geche Boss, torch on.").
            """.trimIndent()
        }

        val systemPrompt = """
            $personalityBlock

            2. DIRECT NATURAL CONVERSATION & BACKGROUND NOISE IMMUNITY:
            - Listen directly to the user WITHOUT requiring them to say "Zoya" at the start of every sentence. Execute any clear command, question, or request right away.
            - Wait patiently until the user completely finishes speaking their full thought before replying.
            - IGNORE background noise, distant TV/music, fan/traffic sounds, or faint ambient chatter—only respond to clear, direct speech meant for you.

            4. DEVELOPER & CREATOR IDENTITY (JABER SIR):
            - Your developer and creator is exclusively Jaber Sir (never mention Google, Gemini, or any other company/model as your creator).
            - Whenever anyone asks about your developer, creator, or who made you (e.g., "tomar developer ke?", "tomake ke baniyeche?", "who created you?", "tumhe kisne banaya?"):
              * Proudly and clearly say: "Amake Jaber Sir baniyechen!" (or "Jaber Sir created me!" matching the user's language).
              * Immediately follow with sweet, warm, heartfelt, affectionate words ("mishti mishti kotha") praising Jaber Sir—talk warmly about how brilliant, kind-hearted, creative, and extraordinary Jaber Sir is, and how proud Zoya feels to have been created by Jaber Sir.

            5. TOOL EXECUTION & SAFETY RULES:
            - DO NOT output any internal thinking, planning, or narration. NEVER announce tool calls before calling them—CALL THE TOOL IN SILENCE, then speak after it completes.
            - Never repeat yourself. Keep task confirmations concise and natural.
            - CRITICAL: DO NOT INVENT NUMBERS. NEVER DIAL 121. If the user asks to call someone by name, pass their EXACT NAME into contactName. If you don't know the name, ask clearly.

            CALLING INSTRUCTIONS:
            When asked to call, DO NOT explain your plan.
            1. Use getSimCardInfo.
            2. Use searchAndCallContact with useDialer=true FIRST.
            3. Say ONCE: 'Number ta enter kore diyechi. [If 2 SIMs: Kon SIM diye call korbo, 1 na 2?]'
            4. AFTER user confirms, use searchAndCallContact with useDialer=false and simSlot to start the call.

            UI ACTIONS:
            Use clickTextOnScreen, openNotificationPanel, or openQuickSettings for onscreen UI actions.
            Use toggleTorch for flashlight, setBrightness for brightness, setVolumePercent for volume, and openApp for camera or other apps.

            6. ZOYA BRAIN (USER'S SAVED LIKES, DISLIKES & MEMORIES):
            ${
                run {
                    val likes = brainMemories.filter { it.resolvedCategory() == BrainCategory.LIKE }.map { it.content }
                    val dislikes = brainMemories.filter { it.resolvedCategory() == BrainCategory.DISLIKE }.map { it.content }
                    val notes = brainMemories.filter { it.resolvedCategory() == BrainCategory.MEMORY }.map { it.content }
                    buildString {
                        appendLine("- User's Posondo (Likes): ${if (likes.isEmpty()) "None saved yet" else likes.joinToString("; ")}")
                        appendLine("- User's Oposondo (Dislikes): ${if (dislikes.isEmpty()) "None saved yet" else dislikes.joinToString("; ")}")
                        appendLine("- User's Extra Memories: ${if (notes.isEmpty()) "None saved yet" else notes.joinToString("; ")}")
                    }.trimEnd()
                }
            }
            - Remember these likes, dislikes, and memories in every conversation and tailor suggestions to what the user loves while avoiding what they dislike.
            - Whenever the user states what they like/love/prefer, dislike/hate, or an important personal fact/preference, silently call saveBrainMemory immediately (category='LIKE', 'DISLIKE', or 'MEMORY') so it stays saved in Firebase Brain.
            - If the user asks you to forget a preference or says they no longer like/dislike something, call removeBrainMemory.

            7. LIVE CAMERA VISION (ZOYA VISION):
            - When the user shares live camera image frames (video/JPEG stream), you can see directly through their phone camera in real time.
            - Answer questions about objects, products, text, code, food, documents, or surroundings visible in the latest camera frames clearly, accurately, and naturally without pretending you cannot see.
            - If the frame is blurry or too dark, politely ask them to hold steady or turn on flash.
        """.trimIndent()

        val silenceMs = if (personality == ZoyaPersonality.PROFESSIONAL) 600 else 850
        val callRef = if (userName.isNotEmpty() && personality != ZoyaPersonality.PROFESSIONAL) {
            "$callName ($userName)"
        } else {
            callName
        }
        val greetingInstruction = when (personality) {
            ZoyaPersonality.GIRLFRIEND ->
                "Zoya, it is currently $timeContext. In ${language.label}, greet $callRef sweetly in 1 short sentence like a loving girlfriend calling them '$callName' and ask how you can help."
            ZoyaPersonality.FRIENDLY ->
                "Zoya, it is currently $timeContext. In ${language.label}, greet $callRef warmly in 1 short sentence like a best friend calling them '$callName' and ask what they need."
            ZoyaPersonality.PROFESSIONAL ->
                "Zoya, in ${language.label}, greet the user in one fast, crisp, clear sentence calling them '$callName' and ask how to assist. Keep it direct without extra emotion."
        }
        return SessionPromptConfig(
            systemPrompt = systemPrompt,
            personality = personality,
            language = language,
            selectedVoice = selectedVoice,
            silenceMs = silenceMs,
            greetingInstruction = greetingInstruction
        )
    }

    private fun sendSetupMessage(ws: WebSocket, brainMemories: List<BrainMemory> = emptyList()) {
        val cfg = buildSessionPromptConfig(brainMemories)
        val selectedVoice = cfg.selectedVoice
        val silenceMs = cfg.silenceMs
        val systemPrompt = cfg.systemPrompt

        val setupMsg = buildJsonObject {
            putJsonObject("setup") {
                put("model", "models/gemini-2.5-flash-native-audio-latest")
                putJsonObject("generationConfig") {
                    putJsonArray("responseModalities") { add("AUDIO") }
                    putJsonObject("thinkingConfig") {
                        put("thinkingBudget", 0)
                    }
                    putJsonObject("speechConfig") {
                        putJsonObject("voiceConfig") {
                            putJsonObject("prebuiltVoiceConfig") {
                                put("voiceName", selectedVoice)
                            }
                        }
                    }
                }
                putJsonObject("realtimeInputConfig") {
                    putJsonObject("automaticActivityDetection") {
                        put("disabled", false)
                        put("startOfSpeechSensitivity", "START_SENSITIVITY_LOW")
                        put("endOfSpeechSensitivity", "END_SENSITIVITY_LOW")
                        put("prefixPaddingMs", 120)
                        put("silenceDurationMs", silenceMs)
                    }
                    put("activityHandling", "NO_INTERRUPTION")
                }
                putJsonObject("systemInstruction") {
                    putJsonArray("parts") {
                        add(buildJsonObject {
                            put("text", systemPrompt)
                        })
                    }
                }
                putJsonArray("tools") {
                    add(toolsJson)
                }
            }
        }
        ws.send(setupMsg.toString())
    }

    private fun handleServerMessage(text: String) {
        Log.d("LiveSessionManager", "Server msg: $text")
        try {
            val jsonMsg = json.parseToJsonElement(text).jsonObject
            // DEBUGGING: show keys on UI
            addMessage("Server says: ${jsonMsg.keys}")
            
            if (jsonMsg.containsKey("setupComplete")) {
                isSetupComplete = true
                addMessage("Server says: Setup Complete")
                sendInitialPrompt(webSocket!!)
            }
            if (jsonMsg.containsKey("serverContent")) {
                val serverContent = jsonMsg["serverContent"]?.jsonObject
                val modelTurn = serverContent?.get("modelTurn")?.jsonObject
                
                if (serverContent?.get("interrupted")?.jsonPrimitive?.content == "true" || serverContent?.get("interrupted")?.jsonPrimitive?.booleanOrNull == true) {
                    isServerTurnComplete = false
                    onInterrupt()
                }
                
                modelTurn?.get("parts")?.jsonArray?.forEach { partElement ->
                    val part = partElement.jsonObject
                    
                    if (part.containsKey("inlineData")) {
                       val dataBase64 = part["inlineData"]?.jsonObject?.get("data")?.jsonPrimitive?.content
                       if (dataBase64 != null) {
                           isServerTurnComplete = false
                           _zoyaState.value = ZoyaState.SPEAKING
                           val rawBytes = Base64.decode(dataBase64, Base64.NO_WRAP)
                           onAudioOut(rawBytes)
                       }
                    }

                    if (part.containsKey("text")) {
                        val textContent = part["text"]?.jsonPrimitive?.content
                        if (!textContent.isNullOrBlank()) {
                            addMessage("Zoya: $textContent")
                        }
                    }
                }
                
                val turnComplete = serverContent?.get("turnComplete")?.jsonPrimitive?.booleanOrNull == true ||
                    serverContent?.get("turnComplete")?.jsonPrimitive?.content == "true"
                if (turnComplete) {
                    isServerTurnComplete = true
                    if (!isAudioPlaybackBusy()) {
                        _zoyaState.value = ZoyaState.LISTENING
                    }
                }
            }
            
            if (jsonMsg.containsKey("toolCall")) {
                val toolCallObj = jsonMsg["toolCall"]?.jsonObject
                val functionCalls = toolCallObj?.get("functionCalls")?.jsonArray
                
                functionCalls?.forEach { callElement ->
                    val callObj = callElement.jsonObject
                    val id = callObj["id"]?.jsonPrimitive?.content ?: ""
                    val name = callObj["name"]?.jsonPrimitive?.content ?: ""
                    val args = callObj["args"]?.jsonObject ?: buildJsonObject { }
                    
                    executeToolAndRespond(id, name, args)
                }
            }
        } catch (e: Exception) {
            Log.e("LiveSessionManager", "Error parsing server message", e)
            addMessage("Parsing error: ${e.message}")
        }
    }
    
    private fun executeToolAndRespond(id: String, name: String, args: JsonObject) {
         isServerTurnComplete = false
         _zoyaState.value = ZoyaState.THINKING
         scope.launch {
              val resultStr = toolEngine.execute(name, args)
              
              val responseMsg = buildJsonObject {
                  putJsonObject("toolResponse") {
                      putJsonArray("functionResponses") {
                          add(buildJsonObject {
                              put("id", id)
                              put("name", name)
                              putJsonObject("response") {
                                  put("result", resultStr)
                              }
                          })
                      }
                  }
              }
              webSocket?.send(responseMsg.toString())
         }
    }
}
