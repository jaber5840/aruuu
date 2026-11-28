package com.example

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import com.example.live.LiveSessionManager
import com.example.live.ZoyaState
import com.example.overlay.ZoyaOverlayManager
import com.example.tools.ToolExecutionEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.math.abs

class ZoyaForegroundService : Service() {

    private val job = Job()
    private val scope = CoroutineScope(Dispatchers.IO + job)

    private var audioRecord: AudioRecord? = null
    private var audioTrack: AudioTrack? = null
    private var noiseSuppressor: NoiseSuppressor? = null
    private var echoCanceler: AcousticEchoCanceler? = null
    private var gainControl: AutomaticGainControl? = null

    lateinit var liveSessionManager: LiveSessionManager
    private lateinit var toolEngine: ToolExecutionEngine

    private var isRecording = false
    private val silentFrame = ShortArray(320)
    private var noiseFloorRms = 180.0
    private var lastSpeechGateTime = 0L

    // Configuration for Gemini Live Audio (16kHz, Mono, PCM 16-bit)
    private val sampleRate = 16000
    private val channelConfig = AudioFormat.CHANNEL_IN_MONO
    private val audioFormat = AudioFormat.ENCODING_PCM_16BIT
    private val bufferSize = AudioRecord.getMinBufferSize(sampleRate, channelConfig, audioFormat) * 4

    // Configuration for audio output (24kHz, Mono, PCM 16-bit is typical for server output)
    private val outputSampleRate = 24000
    private val outChannelConfig = AudioFormat.CHANNEL_OUT_MONO
    private val outBufferSize = AudioTrack.getMinBufferSize(outputSampleRate, outChannelConfig, audioFormat) * 4

    companion object {
        private val _stateFlow = kotlinx.coroutines.flow.MutableStateFlow(ZoyaState.IDLE)
        val stateFlow: kotlinx.coroutines.flow.StateFlow<ZoyaState> = _stateFlow.asStateFlow()

        var currentState: ZoyaState = ZoyaState.IDLE
            private set
        var onStateChange: ((ZoyaState) -> Unit)? = null

        private val _messages = kotlinx.coroutines.flow.MutableStateFlow<List<String>>(emptyList())
        val messages: kotlinx.coroutines.flow.StateFlow<List<String>> = _messages.asStateFlow()

        // Provide a way to send message from UI to active service if it exists
        var activeService: ZoyaForegroundService? = null
    }

    @Volatile
    private var isWritingAudio = false

    @Volatile
    private var lastPlaybackActivityTime = 0L

    private fun isAudioPlaybackBusy(): Boolean {
        if (isWritingAudio || audioOutputQueue.isNotEmpty()) return true
        val lastTime = lastPlaybackActivityTime
        return lastTime > 0L && (System.currentTimeMillis() - lastTime) < 420L
    }

    override fun onCreate() {
        super.onCreate()
        try {
            activeService = this
            ZoyaOverlayManager.setServiceActive(this, true)
            toolEngine = ToolExecutionEngine(this)
            
            val onAudioOut: (ByteArray) -> Unit = { audioData ->
                playAudio(audioData)
            }
            
            val onInterruptOut: () -> Unit = {
                try {
                    audioOutputQueue.clear()
                    isWritingAudio = false
                    lastPlaybackActivityTime = 0L
                    if (audioTrack?.playState == AudioTrack.PLAYSTATE_PLAYING) {
                        audioTrack?.pause()
                        audioTrack?.flush()
                        audioTrack?.play()
                    }
                } catch (e: Exception) {
                    Log.e("ZoyaDiagnostic", "Error flushing track on interrupt", e)
                }
            }
            
            liveSessionManager = LiveSessionManager(
                context = this,
                toolEngine = toolEngine,
                onAudioOut = onAudioOut,
                onInterrupt = onInterruptOut,
                isAudioPlaybackBusy = { isAudioPlaybackBusy() }
            )

            createNotificationChannel()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                try {
                    startForeground(1, createNotification(), android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
                } catch (e: Exception) {
                    try { startForeground(1, createNotification()) } catch(e: Exception) { }
                }
            } else {
                try { startForeground(1, createNotification()) } catch(e: Exception) { }
            }

            scope.launch {
                liveSessionManager.zoyaState.collect { state ->
                    currentState = state
                    _stateFlow.value = state
                    ZoyaOverlayManager.updateState(state)
                    onStateChange?.invoke(state)
                }
            }
            scope.launch {
                liveSessionManager.messages.collect { msgList ->
                    _messages.value = msgList
                }
            }

            initAudioTrack()
            startMicrophoneLoop()
            liveSessionManager.startSession()
        } catch (e: Exception) {
            Log.e("ZoyaService", "Error in onCreate", e)
        }
    }

    private val audioOutputQueue = java.util.concurrent.LinkedBlockingQueue<ByteArray>()
    private var isAudioPlaybackActive = false

    private fun startAudioPlaybackLoop() {
        isAudioPlaybackActive = true
        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            while (isActive && isAudioPlaybackActive) {
                try {
                    val data = audioOutputQueue.poll(15, java.util.concurrent.TimeUnit.MILLISECONDS)
                    if (data != null) {
                        isWritingAudio = true
                        lastPlaybackActivityTime = System.currentTimeMillis()
                        if (audioTrack?.playState != AudioTrack.PLAYSTATE_PLAYING) {
                            audioTrack?.play()
                        }
                        audioTrack?.write(data, 0, data.size)
                        lastPlaybackActivityTime = System.currentTimeMillis()
                        isWritingAudio = false
                    } else if (!isWritingAudio && audioOutputQueue.isEmpty()) {
                        val lastTime = lastPlaybackActivityTime
                        if (lastTime == 0L || (System.currentTimeMillis() - lastTime) >= 420L) {
                            liveSessionManager.onAudioPlaybackDrained()
                        }
                    }
                } catch (e: Exception) {
                    isWritingAudio = false
                    Log.e("ZoyaDiagnostic", "Playback loop error", e)
                }
            }
        }
    }

    private fun initAudioTrack() {
        try {
            val minBuf = AudioTrack.getMinBufferSize(outputSampleRate, outChannelConfig, audioFormat)
            val finalBuf = if (minBuf > 0) minBuf * 2 else 4096
            
            audioTrack = AudioTrack.Builder()
                .setAudioAttributes(
                    android.media.AudioAttributes.Builder()
                        .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                        .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(audioFormat)
                        .setSampleRate(outputSampleRate)
                        .setChannelMask(outChannelConfig)
                        .build()
                )
                .setBufferSizeInBytes(finalBuf)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
                
            audioTrack?.play()
            startAudioPlaybackLoop()
        } catch (e: Exception) {
            Log.e("ZoyaService", "Error initializing AudioTrack", e)
        }
    }

    private fun playAudio(data: ByteArray) {
        try {
            lastPlaybackActivityTime = System.currentTimeMillis()
            audioOutputQueue.offer(data)
        } catch (e: Exception) {
            Log.e("ZoyaDiagnostic", "Error queueing audio", e)
        }
    }

    private fun startMicrophoneLoop() {
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            Log.e("ZoyaDiagnostic", "Missing RECORD_AUDIO permission")
            return
        }

        try {
            val minBuf = AudioRecord.getMinBufferSize(sampleRate, channelConfig, audioFormat)
            val finalBuf = if (minBuf > 0) minBuf * 2 else 4096
            
            Log.i("ZoyaDiagnostic", "Starting microphone recording. bufSize=$finalBuf")

            val ctx = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                createAttributionContext("zoya_audio")
            } else {
                this
            }
            audioRecord = AudioRecord.Builder()
                .setContext(ctx)
                .setAudioSource(MediaRecorder.AudioSource.VOICE_COMMUNICATION)
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(sampleRate)
                        .setChannelMask(channelConfig)
                        .setEncoding(audioFormat)
                        .build()
                )
                .setBufferSizeInBytes(finalBuf)
                .build()



            if (audioRecord?.state != AudioRecord.STATE_INITIALIZED) {
                Log.e("ZoyaDiagnostic", "AudioRecord initialization failed!")
                return
            }

            val sessionId = audioRecord!!.audioSessionId
            try {
                if (NoiseSuppressor.isAvailable()) {
                    noiseSuppressor = NoiseSuppressor.create(sessionId)?.apply { enabled = true }
                }
                if (AcousticEchoCanceler.isAvailable()) {
                    echoCanceler = AcousticEchoCanceler.create(sessionId)?.apply { enabled = true }
                }
                if (AutomaticGainControl.isAvailable()) {
                    gainControl = AutomaticGainControl.create(sessionId)?.apply { enabled = true }
                }
            } catch (e: Exception) {
                Log.w("ZoyaDiagnostic", "AudioEffect setup warning: ${e.message}")
            }

            audioRecord?.startRecording()
            isRecording = true

            scope.launch(Dispatchers.IO) {
                // 20ms of audio at 16kHz is 320 samples for ultra-low-latency streaming
                val chunkSize = 320
                val audioBuffer = ShortArray(chunkSize)
                var readCount = 0
                while (isActive && isRecording) {
                    try {
                        val readResult = audioRecord?.read(audioBuffer, 0, chunkSize) ?: 0
                        if (readResult > 0) {
                            if (readCount % 50 == 0) {
                                Log.v("ZoyaDiagnostic", "Microphone read loop active. readResult=$readResult")
                            }
                            readCount++
                            processAudio(audioBuffer, readResult)
                        } else {
                            Log.e("ZoyaDiagnostic", "Microphone read failed or empty: $readResult")
                        }
                    } catch (e: Exception) {
                        Log.e("ZoyaDiagnostic", "Error reading audio", e)
                    }
                    // No delay needed here as audioRecord?.read is blocking
                }
                Log.i("ZoyaDiagnostic", "Microphone loop stopped.")
            }
        } catch (e: Exception) {
            Log.e("ZoyaDiagnostic", "Error starting microphone", e)
        }
    }

    private var lastFlushTime = 0L

    private fun processAudio(buffer: ShortArray, length: Int) {
        val state = liveSessionManager.zoyaState.value

        if (state != ZoyaState.IDLE) {
            // Strictly ignore user's mic while Zoya is speaking or speaker is draining
            if (state == ZoyaState.SPEAKING || isAudioPlaybackBusy()) {
                lastSpeechGateTime = 0L
                return
            }

            var sumSq = 0.0
            for (i in 0 until length) {
                val sample = buffer[i].toDouble()
                sumSq += sample * sample
            }
            val rms = kotlin.math.sqrt(sumSq / length.coerceAtLeast(1))
            val now = System.currentTimeMillis()
            val triggerThreshold = maxOf(340.0, noiseFloorRms * 2.4)

            if (rms >= triggerThreshold) {
                lastSpeechGateTime = now
                liveSessionManager.sendAudioData(buffer, length)
            } else {
                // Slowly adapt ambient background noise floor when quiet
                noiseFloorRms = (noiseFloorRms * 0.96 + rms * 0.04).coerceIn(110.0, 450.0)
                if (lastSpeechGateTime > 0L && (now - lastSpeechGateTime) < 700L) {
                    // Keep speech tail intact during short pauses between words
                    liveSessionManager.sendAudioData(buffer, length)
                } else if (length == silentFrame.size) {
                    // Send clean digital silence so background noise does not trigger Gemini VAD
                    liveSessionManager.sendAudioData(silentFrame, length)
                }
            }
        } else {
            // Reconnect if it disconnected unexpectedly
            val now = System.currentTimeMillis()
            if (now - lastFlushTime > 3000) {
                lastFlushTime = now
                liveSessionManager.startSession()
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "STOP") {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? {
        return null
    }

    fun sendTextMessage(text: String) {
        if (::liveSessionManager.isInitialized) {
            liveSessionManager.sendTextMessage(text)
        }
    }

    fun sendVisionFrame(jpegBytes: ByteArray) {
        if (::liveSessionManager.isInitialized) {
            liveSessionManager.sendVideoFrame(jpegBytes)
        }
    }

    fun reconnectSession() {
        if (::liveSessionManager.isInitialized) {
            liveSessionManager.startSession()
        }
    }

    fun refreshSession() {
        if (::liveSessionManager.isInitialized) {
            liveSessionManager.restartSessionWithUpdatedSettings()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        activeService = null
        ZoyaOverlayManager.setServiceActive(this, false)
        isRecording = false
        isAudioPlaybackActive = false
        isWritingAudio = false
        lastPlaybackActivityTime = 0L
        currentState = ZoyaState.IDLE
        _stateFlow.value = ZoyaState.IDLE
        ZoyaOverlayManager.updateState(ZoyaState.IDLE)
        onStateChange?.invoke(currentState)
        audioOutputQueue.clear()
        try { noiseSuppressor?.release() } catch (_: Exception) {}
        try { echoCanceler?.release() } catch (_: Exception) {}
        try { gainControl?.release() } catch (_: Exception) {}
        noiseSuppressor = null
        echoCanceler = null
        gainControl = null
        try { audioRecord?.stop() } catch (e: Exception) {}
        try { audioRecord?.release() } catch (e: Exception) {}
        try { audioTrack?.stop() } catch (e: Exception) {}
        try { audioTrack?.release() } catch (e: Exception) {}
        try { liveSessionManager.stopSession() } catch (e: Exception) {}
        job.cancel()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val serviceChannel = NotificationChannel(
                "ZOYA_CHANNEL",
                "Zoya Assistant Service",
                NotificationManager.IMPORTANCE_LOW
            )
            val manager = getSystemService(NotificationManager::class.java)
            manager?.createNotificationChannel(serviceChannel)
        }
    }

    private fun createNotification(): Notification {
        return NotificationCompat.Builder(this, "ZOYA_CHANNEL")
            .setContentTitle("Zoya is listening...")
            .setContentText("Background assistant active.")
            .setSmallIcon(R.mipmap.ic_launcher_round)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }
}
