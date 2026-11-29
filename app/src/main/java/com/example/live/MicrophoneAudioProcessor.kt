package com.example.live

import java.util.ArrayDeque
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Real-time 16kHz PCM16 speech front-end processor:
 * 1. First-order high-pass filter (~95 Hz) removes fan hum, AC rumble, wind, and DC bias.
 * 2. Adaptive dual-speed noise floor estimator with hysteresis prevents clipping quiet voices
 *    while suppressing steady room noise.
 * 3. 160ms pre-roll ring buffer guarantees the first consonant/syllable of every utterance
 *    is transmitted intact when speech starts.
 * 4. Smooth automatic speech gain + soft limiter brings distant/soft voices to a crisp level
 *    without distortion or pumping.
 * 5. Fast hangover tail (260ms) feeds clean digital silence quickly after speech ends so
 *    Gemini Live end-of-turn VAD triggers immediately.
 */
class MicrophoneAudioProcessor(
    private val sampleRate: Int = 16000,
    private val frameSize: Int = 512,
    private val preRollFramesCount: Int = 5,
    private val speechHangoverMs: Long = 260L
) {
    data class FrameOutput(
        val framesToSend: List<ShortArray>,
        val isSpeechActive: Boolean,
        val normalizedLevel: Float,
        val speechRms: Double
    )

    // High-pass filter state (~95 Hz cutoff at 16 kHz -> alpha ~= 0.964)
    private val hpAlpha = 0.964f
    private var prevRawSample = 0f
    private var prevFilteredSample = 0f

    // Adaptive ambient noise floor tracker
    private var noiseFloorRms = 85.0
    private var speechGateOpen = false
    private var lastSpeechActiveMs = 0L

    // Smooth software AGC state
    private var currentGain = 1.0f
    private val targetSpeechRms = 2400f
    private val maxSoftGain = 3.2f

    // Pre-roll ring buffer holding recent cleaned frames before speech triggers
    private val preRollQueue = ArrayDeque<ShortArray>(preRollFramesCount + 1)
    private val silentFrame = ShortArray(frameSize)
    private var smoothedUiLevel = 0f

    fun reset() {
        prevRawSample = 0f
        prevFilteredSample = 0f
        speechGateOpen = false
        lastSpeechActiveMs = 0L
        currentGain = 1.0f
        smoothedUiLevel = 0f
        preRollQueue.clear()
    }

    fun process(rawInput: ShortArray, length: Int, nowMs: Long = System.currentTimeMillis()): FrameOutput {
        val cleaned = ShortArray(length)
        var sumSq = 0.0
        var zeroCrossings = 0
        var prevSign = 0

        // Pass 1: High-pass filter (removes DC offset & <95Hz fan/AC rumble) + energy/ZCR metrics
        for (i in 0 until length) {
            val x = rawInput[i].toFloat()
            val y = hpAlpha * (prevFilteredSample + x - prevRawSample)
            prevRawSample = x
            prevFilteredSample = y

            val clamped = y.toInt().coerceIn(-32768, 32767).toShort()
            cleaned[i] = clamped

            val d = clamped.toDouble()
            sumSq += d * d

            val sign = if (clamped >= 0) 1 else -1
            if (prevSign != 0 && sign != prevSign) {
                zeroCrossings++
            }
            prevSign = sign
        }

        val rms = sqrt(sumSq / length.coerceAtLeast(1))
        val zcrRatio = zeroCrossings.toDouble() / length.coerceAtLeast(1)

        // Human voice at 16kHz typically sits between 0.015 and 0.45 ZCR; reject pure ultra-low thumps
        val isPlausibleVoiceBand = zcrRatio in 0.012..0.52 || rms > 550.0

        // Sensitive, adaptive speech thresholds (catches soft/natural voices cleanly)
        val openThreshold = maxOf(115.0, noiseFloorRms * 1.85)
        val holdThreshold = maxOf(85.0, noiseFloorRms * 1.45)

        val wasGateOpen = speechGateOpen
        val isInstantVoice = isPlausibleVoiceBand && (
            if (speechGateOpen) rms >= holdThreshold else rms >= openThreshold
        )

        val framesToSend = ArrayList<ShortArray>(preRollFramesCount + 1)

        if (isInstantVoice) {
            speechGateOpen = true
            lastSpeechActiveMs = nowMs

            // Flush pre-roll frames first so the very first consonant/syllable is NEVER clipped
            if (!wasGateOpen && preRollQueue.isNotEmpty()) {
                while (preRollQueue.isNotEmpty()) {
                    val pre = preRollQueue.removeFirst()
                    framesToSend.add(applySmoothGain(pre, rms))
                }
            }
            framesToSend.add(applySmoothGain(cleaned, rms))
        } else {
            // Update ambient noise floor slowly upward, quickly downward
            if (rms < noiseFloorRms) {
                noiseFloorRms = (noiseFloorRms * 0.85 + rms * 0.15).coerceIn(45.0, 320.0)
            } else if (!speechGateOpen) {
                noiseFloorRms = (noiseFloorRms * 0.985 + rms * 0.015).coerceIn(45.0, 320.0)
            }

            if (speechGateOpen && (nowMs - lastSpeechActiveMs) <= speechHangoverMs) {
                // Keep short inter-word pauses natural, with gentle tail fade near end of hangover
                val elapsed = nowMs - lastSpeechActiveMs
                val tailScale = if (elapsed > speechHangoverMs - 80L) {
                    ((speechHangoverMs - elapsed).coerceAtLeast(0L) / 80f).coerceIn(0.15f, 1f)
                } else {
                    1f
                }
                framesToSend.add(applySmoothGain(cleaned, rms, extraScale = tailScale))
            } else {
                speechGateOpen = false
                // Store cleaned audio into pre-roll ring buffer for the next word onset
                if (preRollQueue.size >= preRollFramesCount) {
                    preRollQueue.removeFirst()
                }
                preRollQueue.addLast(cleaned)

                // Gently relax AGC gain back toward 1.0 during silence
                currentGain = currentGain * 0.92f + 1.0f * 0.08f

                // Send crisp digital silence so server VAD closes user turn immediately
                if (length == silentFrame.size) {
                    framesToSend.add(silentFrame)
                } else {
                    framesToSend.add(ShortArray(length))
                }
            }
        }

        // Compute smooth 0..1 visual meter for UI orb
        val rawLevel = if (speechGateOpen) {
            ((ln(1.0 + rms / 90.0) / ln(1.0 + 4500.0 / 90.0)).toFloat()).coerceIn(0.08f, 1f)
        } else {
            0f
        }
        smoothedUiLevel = if (rawLevel > smoothedUiLevel) {
            smoothedUiLevel * 0.45f + rawLevel * 0.55f
        } else {
            smoothedUiLevel * 0.78f + rawLevel * 0.22f
        }

        return FrameOutput(
            framesToSend = framesToSend,
            isSpeechActive = speechGateOpen,
            normalizedLevel = smoothedUiLevel,
            speechRms = rms
        )
    }

    private fun applySmoothGain(frame: ShortArray, frameRms: Double, extraScale: Float = 1f): ShortArray {
        val desiredGain = if (frameRms > 60.0) {
            (targetSpeechRms / frameRms.toFloat()).coerceIn(0.85f, maxSoftGain)
        } else {
            1.0f
        }
        // Smooth gain transitions (faster attack to prevent clipping, gentle release to avoid pumping)
        val alpha = if (desiredGain < currentGain) 0.35f else 0.12f
        currentGain = currentGain * (1f - alpha) + desiredGain * alpha

        val totalGain = currentGain * extraScale
        if (abs(totalGain - 1f) < 0.03f) {
            return frame
        }

        val out = ShortArray(frame.size)
        for (i in frame.indices) {
            val amplified = frame[i] * totalGain
            // Soft knee limiter above 26000 to keep loud speech warm and undistorted
            val limited = when {
                amplified > 26000f -> 26000f + min(6500f, (amplified - 26000f) * 0.35f)
                amplified < -26000f -> -26000f - min(6500f, (-amplified - 26000f) * 0.35f)
                else -> amplified
            }
            out[i] = limited.toInt().coerceIn(-32768, 32767).toShort()
        }
        return out
    }

    companion object {
        /**
         * Computes a normalized 0..1 visual amplitude from 24kHz PCM16 little-endian playback bytes.
         */
        fun computePcm16BytesLevel(pcmBytes: ByteArray): Float {
            if (pcmBytes.size < 2) return 0f
            var sumSq = 0.0
            val sampleCount = pcmBytes.size / 2
            var i = 0
            while (i + 1 < pcmBytes.size) {
                val lo = pcmBytes[i].toInt() and 0xFF
                val hi = pcmBytes[i + 1].toInt() shl 8
                val sample = (hi or lo).toShort().toDouble()
                sumSq += sample * sample
                i += 2
            }
            val rms = sqrt(sumSq / sampleCount.coerceAtLeast(1))
            return ((ln(1.0 + rms / 110.0) / ln(1.0 + 6000.0 / 110.0)).toFloat()).coerceIn(0f, 1f)
        }
    }
}
