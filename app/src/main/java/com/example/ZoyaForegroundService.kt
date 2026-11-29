package com.example

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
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
import android.os.Process
import android.util.Log
import androidx.core.app.NotificationCompat
import com.example.live.LiveSessionManager
import com.example.live.MicrophoneAudioProcessor
import com.example.live.ZoyaState
import com.example.notifications.ZoyaNotificationHelper
import com.example.notifications.ZoyaNotificationRepository
import com.example.overlay.ZoyaOverlayManager
import com.example.supabase.SupabaseAuthManager
import com.example.supabase.SupabaseConfig
import com.example.tools.ToolExecutionEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread

class ZoyaForegroundService : Service() {

    private val job = Job()
    private val scope = CoroutineScope(Dispatchers.IO + job)

    private var audioRecord: AudioRecord? = null
    private var audioTrack: AudioTrack? = null
    private var noiseSuppressor: NoiseSuppressor? = null
    private var echoCanceler: AcousticEchoCanceler? = null
    private var gainControl: AutomaticGainControl? = null
    private var audioManager: AudioManager? = null
    private var audioFocusRequest: AudioFocusRequest? = null

    private var micThread: Thread? = null
    private var playbackThread: Thread? = null

    lateinit var liveSessionManager: LiveSessionManager
    private lateinit var toolEngine: ToolExecutionEngine

    @Volatile
    private var isRecording = false

    @Volatile
    private var isAudioPlaybackActive = false

    // 16kHz Mono PCM16 capture with 32ms (512-sample) frames for low-latency clean streaming
    private val sampleRate = 16000
    private val captureFrameSamples = 512
    private val channelConfig = AudioFormat.CHANNEL_IN_MONO
    private val audioFormat = AudioFormat.ENCODING_PCM_16BIT

    // 24kHz Mono PCM16 output (Gemini Live native audio output format)
    private val outputSampleRate = 24000
    private val outChannelConfig = AudioFormat.CHANNEL_OUT_MONO

    // Pro speech front-end: high-pass filter + adaptive gate + 160ms pre-roll + smooth AGC
    private val micProcessor = MicrophoneAudioProcessor(
        sampleRate = sampleRate,
        frameSize = captureFrameSamples,
        preRollFramesCount = 5,
        speechHangoverMs = 260L
    )

    @Volatile
    private var isPausedByUser = false

    private var announcementObserverJob: Job? = null

    companion object {
        const val ACTION_PAUSE_ZOYA = "com.example.action.PAUSE_ZOYA"
        const val ACTION_RESUME_ZOYA = "com.example.action.RESUME_ZOYA"
        const val ACTION_STOP_ZOYA = "STOP"
        private const val FOREGROUND_NOTIFICATION_ID = 1

        private val _stateFlow = MutableStateFlow(ZoyaState.IDLE)
        val stateFlow: StateFlow<ZoyaState> = _stateFlow.asStateFlow()

        private val _isPausedFlow = MutableStateFlow(false)
        val isPausedFlow: StateFlow<Boolean> = _isPausedFlow.asStateFlow()

        private val _audioLevelFlow = MutableStateFlow(0f)
        val audioLevelFlow: StateFlow<Float> = _audioLevelFlow.asStateFlow()

        var currentState: ZoyaState = ZoyaState.IDLE
            private set
        var onStateChange: ((ZoyaState) -> Unit)? = null

        private val _messages = MutableStateFlow<List<String>>(emptyList())
        val messages: StateFlow<List<String>> = _messages.asStateFlow()

        // Provide a way to send message from UI to active service if it exists
        var activeService: ZoyaForegroundService? = null
    }

    private val audioOutputQueue = LinkedBlockingQueue<ByteArray>()

    @Volatile
    private var isWritingAudio = false

    @Volatile
    private var lastPlaybackActivityTime = 0L

    @Volatile
    private var lastHardwareDrainCompleteTime = 0L

    private val totalPlaybackFramesWritten = AtomicLong(0L)
    private val playbackHeadOffset = AtomicLong(0L)

    // Tiny room-echo settle guard after AudioTrack hardware actually finishes playing (was 420ms!)
    private val speakerEchoTailGuardMs = 115L

    private fun isAudioPlaybackBusy(): Boolean {
        if (isWritingAudio || audioOutputQueue.isNotEmpty()) return true
        val track = audioTrack
        val writtenFrames = totalPlaybackFramesWritten.get()
        if (track != null && writtenFrames > 0L && track.playState == AudioTrack.PLAYSTATE_PLAYING) {
            val headPos = (track.playbackHeadPosition.toLong() and 0xFFFFFFFFL) - playbackHeadOffset.get()
            if (headPos < writtenFrames - 240L) {
                // Hardware AudioTrack buffer still has >10ms of audio queued to speaker
                lastHardwareDrainCompleteTime = 0L
                return true
            }
            if (lastHardwareDrainCompleteTime == 0L) {
                lastHardwareDrainCompleteTime = System.currentTimeMillis()
            }
            val sinceDrain = System.currentTimeMillis() - lastHardwareDrainCompleteTime
            val guardMs = if (isHeadsetConnected()) 25L else speakerEchoTailGuardMs
            return sinceDrain < guardMs
        }
        val lastTime = lastPlaybackActivityTime
        val fallbackGuard = if (isHeadsetConnected()) 40L else 150L
        return lastTime > 0L && (System.currentTimeMillis() - lastTime) < fallbackGuard
    }

    private fun isHeadsetConnected(): Boolean {
        val am = audioManager ?: return false
        return try {
            val devices = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            devices.any { device ->
                when (device.type) {
                    AudioDeviceInfo.TYPE_WIRED_HEADSET,
                    AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                    AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
                    AudioDeviceInfo.TYPE_USB_HEADSET,
                    AudioDeviceInfo.TYPE_BLE_HEADSET -> true
                    else -> false
                }
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun requestVoiceAudioFocus() {
        val am = audioManager ?: return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANT)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    .setAcceptsDelayedFocusGain(false)
                    .build()
                audioFocusRequest = req
                am.requestAudioFocus(req)
            } else {
                @Suppress("DEPRECATION")
                am.requestAudioFocus(
                    null,
                    AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
                )
            }
        } catch (e: Exception) {
            Log.w("ZoyaDiagnostic", "Audio focus request warning: ${e.message}")
        }
    }

    private fun abandonVoiceAudioFocus() {
        val am = audioManager ?: return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                audioFocusRequest?.let { am.abandonAudioFocusRequest(it) }
                audioFocusRequest = null
            } else {
                @Suppress("DEPRECATION")
                am.abandonAudioFocus(null)
            }
        } catch (_: Exception) {}
    }

    override fun onCreate() {
        super.onCreate()
        try {
            activeService = this
            audioManager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ZoyaOverlayManager.setServiceActive(this, true)
            toolEngine = ToolExecutionEngine(this)

            val onAudioOut: (ByteArray) -> Unit = { audioData ->
                playAudio(audioData)
            }

            val onInterruptOut: () -> Unit = {
                flushAudioOutputImmediately()
            }

            liveSessionManager = LiveSessionManager(
                context = this,
                toolEngine = toolEngine,
                onAudioOut = onAudioOut,
                onInterrupt = onInterruptOut,
                isAudioPlaybackBusy = { isAudioPlaybackBusy() }
            )

            createNotificationChannel()
            ZoyaNotificationHelper.ensureUpdatesChannel(this)
            ZoyaNotificationHelper.scheduleBackgroundAnnouncementSync(this)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                try {
                    startForeground(FOREGROUND_NOTIFICATION_ID, createNotification(), android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
                } catch (e: Exception) {
                    try { startForeground(FOREGROUND_NOTIFICATION_ID, createNotification()) } catch (_: Exception) {}
                }
            } else {
                try { startForeground(FOREGROUND_NOTIFICATION_ID, createNotification()) } catch (_: Exception) {}
            }

            scope.launch {
                liveSessionManager.zoyaState.collect { state ->
                    currentState = state
                    _stateFlow.value = state
                    if (state == ZoyaState.IDLE || state == ZoyaState.THINKING) {
                        _audioLevelFlow.value = 0f
                    }
                    ZoyaOverlayManager.updateState(state)
                    onStateChange?.invoke(state)
                    updateForegroundNotification()
                }
            }
            scope.launch {
                liveSessionManager.messages.collect { msgList ->
                    _messages.value = msgList
                }
            }

            startRealtimeAnnouncementListener()
            requestVoiceAudioFocus()
            initAudioTrack()
            startMicrophoneLoop()
            liveSessionManager.startSession()
        } catch (e: Exception) {
            Log.e("ZoyaService", "Error in onCreate", e)
        }
    }

    private fun flushAudioOutputImmediately() {
        try {
            audioOutputQueue.clear()
            isWritingAudio = false
            lastPlaybackActivityTime = 0L
            lastHardwareDrainCompleteTime = 0L
            totalPlaybackFramesWritten.set(0L)
            _audioLevelFlow.value = 0f
            audioTrack?.let { track ->
                if (track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                    track.pause()
                    track.flush()
                    playbackHeadOffset.set(track.playbackHeadPosition.toLong() and 0xFFFFFFFFL)
                    track.play()
                }
            }
        } catch (e: Exception) {
            Log.e("ZoyaDiagnostic", "Error flushing track on interrupt", e)
        }
    }

    private fun startAudioPlaybackLoop() {
        isAudioPlaybackActive = true
        playbackThread = thread(start = true, name = "ZoyaAudioOut") {
            try {
                Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
            } catch (_: Exception) {}

            while (isAudioPlaybackActive && !Thread.currentThread().isInterrupted) {
                try {
                    val data = audioOutputQueue.poll(10, TimeUnit.MILLISECONDS)
                    if (data != null) {
                        isWritingAudio = true
                        lastHardwareDrainCompleteTime = 0L
                        lastPlaybackActivityTime = System.currentTimeMillis()
                        val track = audioTrack
                        if (track != null) {
                            if (track.playState != AudioTrack.PLAYSTATE_PLAYING) {
                                playbackHeadOffset.set(track.playbackHeadPosition.toLong() and 0xFFFFFFFFL)
                                totalPlaybackFramesWritten.set(0L)
                                track.play()
                            }
                            _audioLevelFlow.value = MicrophoneAudioProcessor.computePcm16BytesLevel(data)
                            val writtenBytes = track.write(data, 0, data.size, AudioTrack.WRITE_BLOCKING)
                            if (writtenBytes > 0) {
                                totalPlaybackFramesWritten.addAndGet((writtenBytes / 2).toLong())
                            }
                        }
                        lastPlaybackActivityTime = System.currentTimeMillis()
                        isWritingAudio = false
                    } else if (!isWritingAudio && audioOutputQueue.isEmpty()) {
                        if (!isAudioPlaybackBusy()) {
                            totalPlaybackFramesWritten.set(0L)
                            audioTrack?.let { track ->
                                playbackHeadOffset.set(track.playbackHeadPosition.toLong() and 0xFFFFFFFFL)
                            }
                            if (currentState == ZoyaState.SPEAKING) {
                                _audioLevelFlow.value = 0f
                            }
                            liveSessionManager.onAudioPlaybackDrained()
                        }
                    }
                } catch (_: InterruptedException) {
                    break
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
            // Tight 1.5x minimum buffer starts first syllable immediately without crackles
            val finalBuf = if (minBuf > 0) (minBuf * 3 / 2).coerceAtLeast(minBuf) else 3072

            val builder = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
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

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                builder.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            }

            audioTrack = builder.build()
            playbackHeadOffset.set(0L)
            totalPlaybackFramesWritten.set(0L)
            audioTrack?.play()
            startAudioPlaybackLoop()
        } catch (e: Exception) {
            Log.e("ZoyaService", "Error initializing AudioTrack", e)
        }
    }

    private fun playAudio(data: ByteArray) {
        try {
            lastHardwareDrainCompleteTime = 0L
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
            val finalBuf = if (minBuf > 0) maxOf(minBuf * 2, captureFrameSamples * 4) else 4096

            Log.i("ZoyaDiagnostic", "Starting enhanced microphone loop. bufSize=$finalBuf")

            val ctx = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                createAttributionContext("zoya_audio")
            } else {
                this
            }

            // VOICE_COMMUNICATION enables hardware AEC/NS; fallback to VOICE_RECOGNITION if init fails
            audioRecord = buildAudioRecord(ctx, MediaRecorder.AudioSource.VOICE_COMMUNICATION, finalBuf)
                ?: buildAudioRecord(ctx, MediaRecorder.AudioSource.VOICE_RECOGNITION, finalBuf)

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

            micProcessor.reset()
            audioRecord?.startRecording()
            isRecording = true

            micThread = thread(start = true, name = "ZoyaMicCapture") {
                try {
                    Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
                } catch (_: Exception) {}

                val audioBuffer = ShortArray(captureFrameSamples)
                while (isRecording && !Thread.currentThread().isInterrupted) {
                    try {
                        val readResult = audioRecord?.read(
                            audioBuffer,
                            0,
                            captureFrameSamples,
                            AudioRecord.READ_BLOCKING
                        ) ?: 0
                        if (readResult > 0) {
                            processAudio(audioBuffer, readResult)
                        } else if (readResult < 0) {
                            Log.w("ZoyaDiagnostic", "Microphone read error: $readResult")
                        }
                    } catch (e: Exception) {
                        Log.e("ZoyaDiagnostic", "Error reading audio", e)
                    }
                }
                Log.i("ZoyaDiagnostic", "Microphone loop stopped.")
            }
        } catch (e: Exception) {
            Log.e("ZoyaDiagnostic", "Error starting microphone", e)
        }
    }

    private fun buildAudioRecord(ctx: Context, source: Int, bufSize: Int): AudioRecord? {
        return try {
            val record = AudioRecord.Builder()
                .setContext(ctx)
                .setAudioSource(source)
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(sampleRate)
                        .setChannelMask(channelConfig)
                        .setEncoding(audioFormat)
                        .build()
                )
                .setBufferSizeInBytes(bufSize)
                .build()
            if (record.state == AudioRecord.STATE_INITIALIZED) {
                record
            } else {
                record.release()
                null
            }
        } catch (e: Exception) {
            Log.w("ZoyaDiagnostic", "AudioRecord source=$source failed: ${e.message}")
            null
        }
    }

    private var lastFlushTime = 0L

    private fun processAudio(buffer: ShortArray, length: Int) {
        val state = liveSessionManager.zoyaState.value

        if (state != ZoyaState.IDLE) {
            val speakingOrDraining = state == ZoyaState.SPEAKING || isAudioPlaybackBusy()
            if (speakingOrDraining) {
                // Full-duplex instant barge-in when wearing headphones/Bluetooth (no speaker echo!)
                if (isHeadsetConnected()) {
                    val processed = micProcessor.process(buffer, length)
                    if (processed.isSpeechActive && processed.speechRms >= 260.0) {
                        flushAudioOutputImmediately()
                        liveSessionManager.interruptCurrentPlayback()
                        _audioLevelFlow.value = processed.normalizedLevel
                        processed.framesToSend.forEach { frame ->
                            liveSessionManager.sendAudioData(frame, frame.size, allowDuringSpeaking = true)
                        }
                    }
                } else {
                    // On loudspeaker, pause mic cleanly during playback to prevent self-echo
                    micProcessor.reset()
                }
                return
            }

            val processed = micProcessor.process(buffer, length)
            if (state == ZoyaState.LISTENING) {
                _audioLevelFlow.value = processed.normalizedLevel
            }
            for (frame in processed.framesToSend) {
                liveSessionManager.sendAudioData(frame, frame.size)
            }
        } else {
            _audioLevelFlow.value = 0f
            // Reconnect only if not manually paused by the user
            if (!isPausedByUser) {
                val now = System.currentTimeMillis()
                if (now - lastFlushTime > 3000) {
                    lastFlushTime = now
                    liveSessionManager.startSession()
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_ZOYA -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_PAUSE_ZOYA -> {
                pauseZoyaInBackground()
                return START_STICKY
            }
            ACTION_RESUME_ZOYA -> {
                resumeZoyaInBackground()
                return START_STICKY
            }
        }
        return START_STICKY
    }

    fun pauseZoyaInBackground() {
        if (isPausedByUser) return
        isPausedByUser = true
        _isPausedFlow.value = true
        _audioLevelFlow.value = 0f
        stopMicrophoneOnly()
        flushAudioOutputImmediately()
        if (::liveSessionManager.isInitialized) {
            liveSessionManager.stopSession()
        }
        abandonVoiceAudioFocus()
        updateForegroundNotification()
    }

    fun resumeZoyaInBackground() {
        if (!isPausedByUser && isRecording && currentState != ZoyaState.IDLE) return
        isPausedByUser = false
        _isPausedFlow.value = false
        requestVoiceAudioFocus()
        if (!isRecording) {
            startMicrophoneLoop()
        }
        if (::liveSessionManager.isInitialized) {
            liveSessionManager.startSession()
        }
        updateForegroundNotification()
    }

    private fun stopMicrophoneOnly() {
        isRecording = false
        try { micThread?.interrupt() } catch (_: Exception) {}
        micThread = null
        try { noiseSuppressor?.release() } catch (_: Exception) {}
        try { echoCanceler?.release() } catch (_: Exception) {}
        try { gainControl?.release() } catch (_: Exception) {}
        noiseSuppressor = null
        echoCanceler = null
        gainControl = null
        try { audioRecord?.stop() } catch (_: Exception) {}
        try { audioRecord?.release() } catch (_: Exception) {}
        audioRecord = null
    }

    private fun startRealtimeAnnouncementListener() {
        announcementObserverJob?.cancel()
        if (!SupabaseConfig.isConfigured()) return
        val repo = ZoyaNotificationRepository(this)
        announcementObserverJob = scope.launch {
            repo.observeAnnouncements()
                .catch { e ->
                    Log.w("ZoyaNotifications", "Background announcement stream warning: ${e.message}")
                }
                .collect { items ->
                    val latest = items.firstOrNull() ?: return@collect
                    ZoyaNotificationHelper.notifyIfNewAnnouncement(
                        context = applicationContext,
                        latest = latest,
                        skipIfMatchesAuthorUid = SupabaseAuthManager.currentSession(applicationContext)?.userId
                    )
                }
        }
    }

    override fun onBind(intent: Intent?): IBinder? {
        return null
    }

    fun sendTextMessage(text: String) {
        if (::liveSessionManager.isInitialized) {
            if (isPausedByUser) {
                resumeZoyaInBackground()
            }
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
            if (isPausedByUser) {
                resumeZoyaInBackground()
            } else {
                liveSessionManager.startSession()
            }
        }
    }

    fun refreshSession() {
        if (::liveSessionManager.isInitialized) {
            if (!isPausedByUser) {
                liveSessionManager.restartSessionWithUpdatedSettings()
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        activeService = null
        ZoyaOverlayManager.setServiceActive(this, false)
        announcementObserverJob?.cancel()
        announcementObserverJob = null
        isPausedByUser = false
        _isPausedFlow.value = false
        isRecording = false
        isAudioPlaybackActive = false
        isWritingAudio = false
        lastPlaybackActivityTime = 0L
        lastHardwareDrainCompleteTime = 0L
        totalPlaybackFramesWritten.set(0L)
        currentState = ZoyaState.IDLE
        _stateFlow.value = ZoyaState.IDLE
        _audioLevelFlow.value = 0f
        ZoyaOverlayManager.updateState(ZoyaState.IDLE)
        onStateChange?.invoke(currentState)
        audioOutputQueue.clear()
        try { micThread?.interrupt() } catch (_: Exception) {}
        try { playbackThread?.interrupt() } catch (_: Exception) {}
        micThread = null
        playbackThread = null
        abandonVoiceAudioFocus()
        try { noiseSuppressor?.release() } catch (_: Exception) {}
        try { echoCanceler?.release() } catch (_: Exception) {}
        try { gainControl?.release() } catch (_: Exception) {}
        noiseSuppressor = null
        echoCanceler = null
        gainControl = null
        try { audioRecord?.stop() } catch (_: Exception) {}
        try { audioRecord?.release() } catch (_: Exception) {}
        try { audioTrack?.stop() } catch (_: Exception) {}
        try { audioTrack?.release() } catch (_: Exception) {}
        try { liveSessionManager.stopSession() } catch (_: Exception) {}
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

    private fun updateForegroundNotification() {
        try {
            val manager = getSystemService(NotificationManager::class.java) ?: return
            manager.notify(FOREGROUND_NOTIFICATION_ID, createNotification())
        } catch (_: Exception) {}
    }

    private fun createNotification(): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val openAppPendingIntent = PendingIntent.getActivity(
            this,
            100,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val toggleActionIntent = Intent(this, ZoyaForegroundService::class.java).apply {
            action = if (isPausedByUser) ACTION_RESUME_ZOYA else ACTION_PAUSE_ZOYA
        }
        val togglePendingIntent = PendingIntent.getService(
            this,
            if (isPausedByUser) 101 else 102,
            toggleActionIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, ZoyaForegroundService::class.java).apply {
            action = ACTION_STOP_ZOYA
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            103,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = if (isPausedByUser) {
            "Zoya OFF (Background Standby)"
        } else {
            when (currentState) {
                ZoyaState.LISTENING -> "Zoya ON • Listening..."
                ZoyaState.THINKING -> "Zoya ON • Thinking..."
                ZoyaState.SPEAKING -> "Zoya ON • Speaking..."
                ZoyaState.IDLE -> "Zoya ON • Connecting..."
            }
        }
        val subtitle = if (isPausedByUser) {
            "Mic bondho ache. Zoya ON korte niche tap koro."
        } else {
            "Background-e cholche. Zoya OFF korte niche tap koro."
        }
        val toggleLabel = if (isPausedByUser) "Zoya ON" else "Zoya OFF"

        return NotificationCompat.Builder(this, "ZOYA_CHANNEL")
            .setContentTitle(title)
            .setContentText(subtitle)
            .setSmallIcon(R.mipmap.ic_launcher_round)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppPendingIntent)
            .addAction(0, toggleLabel, togglePendingIntent)
            .addAction(0, "Close", stopPendingIntent)
            .build()
    }
}
