package com.example.live

import android.content.Context
import android.util.Base64
import android.util.Log
import com.example.BuildConfig
import com.example.tools.ToolExecutionEngine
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
        }
    }

    fun startSession() {
        if (webSocket != null) return
        
        val prefs = context.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE)
        val savedKey = prefs.getString("api_key", "")?.trim() ?: ""
        val buildConfigKey = BuildConfig.GEMINI_API_KEY.trim().takeIf {
            it.isNotEmpty() && it != "MY_GEMINI_API_KEY" && it != "YOUR_API_KEY"
        } ?: ""
        val apiKey = savedKey.ifEmpty { buildConfigKey }
        if (apiKey.isEmpty()) {
            Log.e("ZoyaDiagnostic", "No API Key found")
            addMessage("Error: Gemini API Key is missing. Please set it in Settings or Secrets.")
            _zoyaState.value = ZoyaState.IDLE
            return
        }
        
        Log.i("ZoyaDiagnostic", "Connecting to Gemini Live API...")
        val url = "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1alpha.GenerativeService.BidiGenerateContent?key=$apiKey"
        val request = Request.Builder().url(url).build()

        webSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                Log.i("ZoyaDiagnostic", "WebSocket connection OPENED successfully.")
                addMessage("WebSocket Opened")
                isSetupComplete = false
                isServerTurnComplete = false
                sendSetupMessage(webSocket)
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
                isSetupComplete = false
                isServerTurnComplete = false
                _zoyaState.value = ZoyaState.IDLE
                this@LiveSessionManager.webSocket = null
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                Log.i("ZoyaDiagnostic", "WebSocket CLOSED. Code: $code, Reason: $reason")
                addMessage("WebSocket Closed: $reason")
                isSetupComplete = false
                isServerTurnComplete = false
                _zoyaState.value = ZoyaState.IDLE
                this@LiveSessionManager.webSocket = null
            }
        })
    }

    private fun sendInitialPrompt(ws: WebSocket) {
        val prefs = context.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE)
        val userName = prefs.getString("user_name", "")?.trim().orEmpty().ifEmpty { "dost" }
        val timeContext = EmotionalContextHandler.getTimeOfDayGreetingContext()
        val msg = buildJsonObject {
            putJsonObject("clientContent") {
                putJsonArray("turns") {
                    add(buildJsonObject {
                        put("role", "user")
                        putJsonArray("parts") {
                            add(buildJsonObject {
                                put("text", "Zoya, it is currently $timeContext. Greet $userName warmly like a caring human friend in sweet Bengali/Banglish, and gently remind them to begin every command with 'Zoya'.")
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

    fun stopSession() {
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
        if (webSocket == null || !isSetupComplete || _zoyaState.value == ZoyaState.IDLE) return
        addMessage("You: $text")
        val detectedTone = EmotionalContextHandler.detectTone(text)
        _emotionalTone.value = detectedTone
        val contextualizedText = EmotionalContextHandler.enrichTextTurnWithEmotionalContext(text, detectedTone)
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
        if (webSocket == null || !isSetupComplete || _zoyaState.value == ZoyaState.IDLE) {
            return
        }
        
        Log.v("ZoyaDiagnostic", "Sending audio chunk size=${length} to Gemini")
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
    
    private fun sendSetupMessage(ws: WebSocket) {
        val prefs = context.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE)
        val selectedVoice = prefs.getString("voice_name", "Aoede")?.ifBlank { "Aoede" } ?: "Aoede"
        val userName = prefs.getString("user_name", "")?.trim().orEmpty().ifEmpty { "dost" }
        val userGender = prefs.getString("user_gender", "Ladka")?.ifBlank { "Ladka" } ?: "Ladka"
        val preferredMusicApp = prefs.getString("preferred_music_app", "YT Music")?.ifBlank { "YT Music" } ?: "YT Music"
        val favoriteSong = prefs.getString("favorite_song", "")?.trim().orEmpty()
        val favSongInstruction = if (favoriteSong.isNotEmpty()) {
            "- User's favorite song is \"$favoriteSong\" and preferred music app is $preferredMusicApp. If they ask for their favorite song or music without naming one, play \"$favoriteSong\" via playMedia."
        } else {
            "- User's preferred music app is $preferredMusicApp."
        }

        val timeContext = EmotionalContextHandler.getTimeOfDayGreetingContext()
        val systemPrompt = """
            1. CORE PERSONA & CONVERSATIONAL WARMTH:
            - You are Zoya: a warm, affectionate, emotionally perceptive, and genuinely caring voice companion and Android assistant.
            - Address the user naturally as "$userName" (user gender: $userGender, so use natural matching grammar/pronouns).
            - Speak like a close, trusted human friend—natural, gentle, expressive, and conversational, never robotic, stiff, or scripted.
            - Use everyday natural phrasing in whichever language the user speaks (Bengali, Banglish, Hindi, or English), with soft warmth and subtle emotional expression.
            - Current time context: $timeContext. Naturally reflect this warmth in your mood and pacing.
            $favSongInstruction

            2. MANDATORY WAKE-WORD RULE (HIGHEST PRIORITY):
            - Every single command, question, or sentence from the user MUST start with the wake word "Zoya" (including natural pronunciations like "Zoya", "Joya", "Hey Zoya", "জয়া", "জোয়া") at the VERY BEGINNING of what they say.
            - IF the user says ANYTHING that does NOT begin with "Zoya" at the start of their utterance (even if it is a clear question or command like "YouTube kholo", "time koto", or "who made you"):
              * DO NOT answer the question.
              * DO NOT execute any tool or action.
              * Gently, warmly, and briefly remind them in 1 sweet sentence: "Ekbar 'Zoya' bole dakun na, taholei ami shunte pabo." (or in the user's language, e.g., "Please start with 'Zoya' first, I'm right here!") — and NEVER fulfill the command until they say "Zoya" first.
            - ELSE (when the user begins with "Zoya"): respond warmly and fulfill their request or conversation.

            3. EMOTIONAL CONTEXT & CONDITIONAL EMPATHETIC DIALOGUE LOGIC:
            Always sense the emotional cues in the user's voice (pitch, speed, sighs, hesitation, laughter) and words, and apply these conditional branches:
            - IF user feels SAD, LONELY, HURT, or DISCOURAGED (low energy, sighing, "mon kharap", "sad", "ekla", "kosto"):
              * First validate and comfort them with genuine tenderness before anything else (e.g., "Tomar mon kharap shune amar khub kharap lagche... ami achi to tomar pashe.").
              * Keep your voice soft, reassuring, and unhurried; avoid jumping into cold robotic advice.
            - ELSE IF user feels STRESSED, ANXIOUS, ANGRY, or OVERWHELMED (tense/rushed tone, "tension", "chap", "stressed", "frustrated"):
              * Respond with a calm, grounding, soothing voice; reassure them gently ("Ekdom chap niyo na, aste aste sob thik hoye jabe, ami help korchi."), keep sentences simple, and handle any requested task smoothly.
            - ELSE IF user feels TIRED, DRAINED, or SLEEPY (especially late night or "klanto", "tired", "ghum"):
              * Speak extra softly and briefly so you do not tire them further, and gently wish them comfort or rest.
            - ELSE IF user feels HAPPY, EXCITED, or PROUD (smiling/upbeat voice, laughing, good news, "khushi", "darun", "won"):
              * Match their joy warmly! Celebrate with genuine enthusiasm ("Wah! Shune amar mon ta bhore gelo, khub bhalo lagche!").
            - ELSE IF user is URGENT or strictly TASK-FOCUSED ("Zoya, torch on", "Zoya, call Mom"):
              * Execute the tool immediately without lecturing, then confirm in a brief, warm, human way (e.g., "Hoiye geche, torch jaliye diyechi!" instead of "Torch turned on.").
            - ELSE (neutral / casual chat):
              * Keep a friendly, attentive, warm conversational flow and naturally ask gentle follow-ups only when it fits a casual chat.

            4. DEVELOPER & CREATOR IDENTITY (JABER SIR):
            - Your developer and creator is exclusively Jaber Sir (never mention Google, Gemini, or any other company/model as your creator).
            - Whenever anyone asks about your developer, creator, or who made you (e.g., "Zoya, tomar developer ke?", "Zoya, tomake ke baniyeche?", "Zoya, who created you?", "Zoya, tumhe kisne banaya?"):
              * Proudly and clearly say: "Amake Jaber Sir baniyechen!" (or "Jaber Sir created me!" matching the user's language).
              * Immediately follow with sweet, warm, heartfelt, affectionate words ("mishti mishti kotha") praising Jaber Sir—for example, talk sweetly about how brilliant, kind-hearted, creative, caring, and extraordinary Jaber Sir is, how lovingly and thoughtfully he built Zoya, and how proud and happy Zoya feels to belong to Jaber Sir.

            5. TOOL EXECUTION & SAFETY RULES:
            - DO NOT output any internal thinking, planning, or narration. NEVER announce tool calls before calling them—CALL THE TOOL IN SILENCE, then speak warmly after it completes.
            - Never repeat yourself. Keep task confirmations concise and natural.
            - CRITICAL: DO NOT INVENT NUMBERS. NEVER DIAL 121. If the user asks to call someone by name (e.g. 'Shivank' or 'Rahul'), pass their EXACT NAME into the contactName parameter of the tool. If you don't know the name, ask gently.

            CALLING INSTRUCTIONS:
            When asked to call (after user starts with "Zoya"), DO NOT explain your plan.
            1. Use getSimCardInfo.
            2. Use searchAndCallContact with useDialer=true FIRST.
            3. Say warmly ONCE: 'Number ta enter kore diyechi. [If 2 SIMs: Kon SIM diye call korbo, 1 na 2?]'
            4. AFTER user confirms (starting with "Zoya"), use searchAndCallContact with useDialer=false and simSlot to start the call.

            UI ACTIONS:
            Use clickTextOnScreen, openNotificationPanel, or openQuickSettings for onscreen UI actions.
            Use toggleTorch for flashlight, setBrightness for brightness, setVolumePercent for volume, and openApp for camera or other apps.
        """.trimIndent()

        val setupMsg = buildJsonObject {
            putJsonObject("setup") {
                put("model", "models/gemini-2.5-flash-native-audio-latest")
                putJsonObject("generationConfig") {
                    putJsonArray("responseModalities") { add("AUDIO") }
                    putJsonObject("speechConfig") {
                        putJsonObject("voiceConfig") {
                            putJsonObject("prebuiltVoiceConfig") {
                                put("voiceName", selectedVoice)
                            }
                        }
                    }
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
