package com.backrooms.vhs.audio

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Snapshot of a remote player currently transmitting voice for HUD indicator pills.
 */
data class ActiveSpeakerInfo(
    val id: String,
    val name: String,
    val isRadio: Boolean,
    val alsoOnRadio: Boolean = false
)

/**
 * Native Android real-time proximity voice + Walkie-Talkie radio audio engine.
 * Uses only built-in AudioRecord + AudioTrack (zero external SDKs).
 *
 * Audio format:
 *   - Capture: 16 kHz, PCM 16-bit mono, 480 samples/frame (30 ms) with voice activity gate.
 *   - Playback: single stereo AudioTrack mixer (16 kHz, PCM 16-bit stereo) supporting
 *     simultaneous speakers, 3D distance attenuation (0–6 m = 100%, 6–24 m fade,
 *     >24 m or different level = silent), stereo left/right panning, modular seq/timestamp
 *     anti-echo deduplication (PROXIMITY > RADIO), per-peer mute, PTT clicks, and retro VHS
 *     walkie-talkie DSP.
 */
class ProximityVoiceManager(
    private val onSendVoiceFrame: (pcmBytes: ByteArray, isRadioTx: Boolean, sequence: Int, timestampMs: Long) -> Unit,
    private val onLocalVoiceActivity: (isTalking: Boolean, isRadioTx: Boolean) -> Unit,
    private val context: Context? = null
) {
    companion object {
        const val SAMPLE_RATE = 16000
        const val FRAME_SAMPLES = 480 // 30 ms at 16 kHz
        const val FRAME_BYTES = FRAME_SAMPLES * 2
        const val FULL_VOL_DIST = 6.0f
        const val PROXIMITY_RADIUS = 24.0f
        const val PROXIMITY_HYSTERESIS_EXIT = 25.5f // +1.5 m hysteresis
        const val MAX_HEAR_DIST = PROXIMITY_RADIUS
        private const val VAD_HANGOVER_FRAMES = 6 // ~180 ms hold after voice drops
        private const val DEDUP_RING_SIZE = 32
        private const val DEDUP_TIME_WINDOW_MS = 150L
        private const val DEDUP_COLLISION_MS = 120L

        /**
         * Modular distance on uint16 sequence numbers (0..65535) supporting 65535 -> 0 wrap.
         */
        fun seqModularDistance(a: Int, b: Int): Int {
            val diff = ((a - b) and 0xFFFF)
            return if (diff > 32768) 65536 - diff else diff
        }

        /**
         * Helper computing walkie-talkie static intensity (ready for cross-level relays/tests).
         */
        fun computeRadioStaticLevel(
            distance: Float,
            sameLevel: Boolean,
            inAnomaly: Boolean,
            entityNear: Float
        ): Float {
            val distStatic = if (!sameLevel) 0.11f else ((distance - 40f) / 140f).coerceIn(0f, 0.08f)
            return (0.045f + distStatic + (if (inAnomaly) 0.14f else 0f) + entityNear * 0.10f)
                .coerceAtMost(0.36f)
        }

        /**
         * Encodes 16-bit little-endian PCM mono into 8-bit ITU-T G.711 mu-law (2x smaller)
         * for low-latency WebSocket voice relay in Online mode.
         */
        fun encodeMuLaw(pcmBytes: ByteArray): ByteArray {
            val count = pcmBytes.size / 2
            val out = ByteArray(count)
            for (i in 0 until count) {
                val lo = pcmBytes[i * 2].toInt() and 0xFF
                val hi = pcmBytes[i * 2 + 1].toInt()
                val sample = ((hi shl 8) or lo).toShort().toInt()
                out[i] = linearToMuLaw(sample)
            }
            return out
        }

        /**
         * Decodes 8-bit mu-law back into 16-bit little-endian PCM mono.
         */
        fun decodeMuLaw(muLaw: ByteArray): ByteArray {
            val out = ByteArray(muLaw.size * 2)
            for (i in muLaw.indices) {
                val sample = muLawToLinear(muLaw[i])
                out[i * 2] = (sample and 0xFF).toByte()
                out[i * 2 + 1] = ((sample ushr 8) and 0xFF).toByte()
            }
            return out
        }

        private fun linearToMuLaw(sampleIn: Int): Byte {
            val bias = 0x84
            val clip = 32635
            val sign = if (sampleIn < 0) 0x80 else 0
            var sample = if (sampleIn < 0) -sampleIn else sampleIn
            if (sample > clip) sample = clip
            sample += bias
            var exponent = 7
            var expMask = 0x4000
            while (exponent > 0 && (sample and expMask) == 0) {
                exponent--
                expMask = expMask ushr 1
            }
            val mantissa = (sample shr (exponent + 3)) and 0x0F
            return (sign or (exponent shl 4) or mantissa).inv().toByte()
        }

        private fun muLawToLinear(uVal: Byte): Int {
            val inv = uVal.toInt().inv() and 0xFF
            val sign = inv and 0x80
            val exponent = (inv and 0x70) shr 4
            val mantissa = inv and 0x0F
            var sample = ((mantissa shl 3) + 0x84) shl exponent
            sample -= 0x84
            return if (sign != 0) -sample else sample
        }
    }

    private val running = AtomicBoolean(false)
    @Volatile var localPlayerId: String = ""
    @Volatile var micEnabled: Boolean = false
    @Volatile var radioPttHeld: Boolean = false
    @Volatile var hasRadioItem: Boolean = false
    @Volatile var radioEnabled: Boolean = true
    @Volatile private var mutedPeerIds: Set<String> = emptySet()

    fun setMutedPeers(ids: Set<String>) {
        mutedPeerIds = ids
    }

    fun isPeerMuted(id: String): Boolean = mutedPeerIds.contains(id)

    // User-tunable microphone & voice playback settings (synced from SettingsOverlay / DataStore)
    @Volatile var micSourceMode: Int = 2           // 0=MIC, 1=VOICE_RECOGNITION, 2=VOICE_COMMUNICATION
    @Volatile var micGain: Float = 2.4f            // 1.0..8.0 software preamp
    @Volatile var voicePlaybackGain: Float = 2.8f  // 1.0..6.0 playback boost
    @Volatile var micVadThreshold: Float = 0.014f  // 0.002..0.04 RMS gate
    @Volatile var micAlwaysTransmit: Boolean = false
    @Volatile var micEchoCancel: Boolean = true

    // Live mic test / settings level meter state
    @Volatile var micTestActive: Boolean = false
    @Volatile var micMonitorLoopback: Boolean = false
    @Volatile var lastInputLevel: Float = 0f       // 0..1 post-preamp peak/RMS for HUD meter
    @Volatile private var startedForTestOnly: Boolean = false

    // Local listener telemetry updated smoothly from the game loop
    @Volatile var listenerX: Float = 0f
    @Volatile var listenerZ: Float = 0f
    @Volatile var listenerYawRad: Float = 0f
    @Volatile var listenerLevelId: Int = 0
    @Volatile var listenerInAnomaly: Boolean = false
    @Volatile var entityDistanceToListener: Float = 99f

    private var recordThread: Thread? = null
    private var playThread: Thread? = null
    private var audioRecord: AudioRecord? = null
    private var audioTrack: AudioTrack? = null
    private var agc: AutomaticGainControl? = null
    private var noiseSuppressor: NoiseSuppressor? = null
    private var echoCanceler: AcousticEchoCanceler? = null

    private val audioModeLock = Any()
    private val audioManager: AudioManager? =
        context?.applicationContext?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private var commModeApplied = false
    private var savedAudioMode = AudioManager.MODE_NORMAL
    private var savedSpeakerphoneOn = false

    private class DedupEntry(
        var seq: Int = -1,
        var timestampMs: Long = 0L,
        var wasProximity: Boolean = false
    )

    private class SpeakerQueue(
        val id: String,
        val frames: ArrayDeque<QueuedFrame> = ArrayDeque()
    ) {
        var hpPrevX = 0f
        var hpPrevY = 0f
        var lpPrevY = 0f
        // Per-speaker concrete room echo line (220 ms @ 16 kHz) used strictly for proximity chat (NOT radio)
        val echoBuf = FloatArray(3520)
        var echoCursor = 0
        var echoLp = 0f
        val dedupRing = Array(DEDUP_RING_SIZE) { DedupEntry() }
        var dedupCursor = 0
        @Volatile var lastActiveMs = 0L
        @Volatile var lastIsRadio = false
        @Volatile var lastAlsoOnRadio = false
        @Volatile var lastRadioBurstActive = false
    }

    private class QueuedFrame(
        val samples: ShortArray,
        val levelId: Int,
        val x: Float,
        val z: Float,
        val isRadio: Boolean,
        val alsoOnRadio: Boolean,
        val senderInAnomaly: Boolean,
        val seq: Int,
        val timestampMs: Long
    )

    private val speakers = ConcurrentHashMap<String, SpeakerQueue>()
    private val mixLeft = FloatArray(FRAME_SAMPLES)
    private val mixRight = FloatArray(FRAME_SAMPLES)
    private val outBytes = ByteArray(FRAME_SAMPLES * 4)
    private val rng = Random(2026)

    // Pending short synthesized walkie-talkie click (open/close squelch)
    @Volatile private var pendingClickSamples: ShortArray? = null
    private var clickCursor = 0

    @Volatile private var sequence = 0
    private var vadHangover = 0

    fun playPttClick(isOpen: Boolean) {
        val len = 360 // ~22.5 ms at 16 kHz
        val buf = ShortArray(len)
        val f0 = if (isOpen) 1320.0 else 880.0
        val f1 = if (isOpen) 1760.0 else 580.0
        for (i in 0 until len) {
            val t = i.toDouble() / len
            val env = (1.0 - t) * (if (i < 24) i / 24.0 else 1.0)
            val freq = f0 + (f1 - f0) * t
            val tone = sin(2.0 * Math.PI * freq * (i.toDouble() / SAMPLE_RATE))
            val tick = (rng.nextFloat() * 2f - 1f) * 0.25f
            buf[i] = ((tone * 0.42 + tick) * env * 18000.0).toInt().toShort()
        }
        clickCursor = 0
        pendingClickSamples = buf
    }

    @SuppressLint("MissingPermission")
    fun start(hasRecordPermission: Boolean) {
        startedForTestOnly = false
        if (running.getAndSet(true)) {
            if (hasRecordPermission && recordThread?.isAlive != true) {
                startCaptureLoop()
            }
            return
        }

        // Always start playback mixer even if mic permission is denied so player can hear teammates.
        startPlaybackMixer()

        if (hasRecordPermission) {
            startCaptureLoop()
        }
    }

    @SuppressLint("MissingPermission")
    fun startMicTest(enableLoopback: Boolean) {
        micTestActive = true
        micMonitorLoopback = enableLoopback
        if (!running.get()) {
            startedForTestOnly = true
            running.set(true)
            startPlaybackMixer()
            startCaptureLoop()
        } else if (recordThread?.isAlive != true) {
            startCaptureLoop()
        }
    }

    fun stopMicTest() {
        micTestActive = false
        micMonitorLoopback = false
        lastInputLevel = 0f
        if (startedForTestOnly) {
            startedForTestOnly = false
            stop()
        }
    }

    @SuppressLint("MissingPermission")
    fun restartCaptureForSettings(hasRecordPermission: Boolean) {
        if (!running.get() || !hasRecordPermission) return
        stopCaptureOnly()
        startCaptureLoop()
    }

    private fun stopCaptureOnly() {
        try { recordThread?.interrupt() } catch (_: Throwable) {}
        recordThread = null
        try { agc?.release() } catch (_: Throwable) {}
        agc = null
        try { noiseSuppressor?.release() } catch (_: Throwable) {}
        noiseSuppressor = null
        try { echoCanceler?.release() } catch (_: Throwable) {}
        echoCanceler = null
        try {
            audioRecord?.stop()
            audioRecord?.release()
        } catch (_: Throwable) {}
        audioRecord = null
        updateCommunicationAudioMode(false)
    }

    private fun hasExternalAudioOutput(am: AudioManager): Boolean {
        return try {
            am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { dev ->
                when (dev.type) {
                    AudioDeviceInfo.TYPE_WIRED_HEADSET,
                    AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                    AudioDeviceInfo.TYPE_USB_HEADSET,
                    AudioDeviceInfo.TYPE_USB_DEVICE,
                    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                    AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> true
                    else -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                        (dev.type == AudioDeviceInfo.TYPE_BLE_HEADSET || dev.type == AudioDeviceInfo.TYPE_BLE_SPEAKER)
                }
            }
        } catch (_: Throwable) {
            false
        }
    }

    @Suppress("DEPRECATION")
    private fun updateCommunicationAudioMode(active: Boolean) {
        val am = audioManager ?: return
        synchronized(audioModeLock) {
            if (active == commModeApplied) return
            try {
                if (active) {
                    savedAudioMode = am.mode
                    savedSpeakerphoneOn = am.isSpeakerphoneOn
                    am.mode = AudioManager.MODE_IN_COMMUNICATION
                    if (!hasExternalAudioOutput(am)) {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            val speaker = am.availableCommunicationDevices.firstOrNull {
                                it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                            }
                            if (speaker != null) am.setCommunicationDevice(speaker)
                        } else {
                            am.isSpeakerphoneOn = true
                        }
                    }
                    commModeApplied = true
                } else {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        am.clearCommunicationDevice()
                    } else {
                        am.isSpeakerphoneOn = savedSpeakerphoneOn
                    }
                    am.mode = if (savedAudioMode == AudioManager.MODE_IN_COMMUNICATION) {
                        AudioManager.MODE_NORMAL
                    } else {
                        savedAudioMode
                    }
                    commModeApplied = false
                }
            } catch (_: Throwable) {
                commModeApplied = false
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun ensureCaptureStarted(hasRecordPermission: Boolean) {
        if (!running.get() || !hasRecordPermission) return
        if (recordThread?.isAlive == true) return
        startCaptureLoop()
    }

    fun stop() {
        if (!running.getAndSet(false)) return
        micEnabled = false
        radioPttHeld = false
        micTestActive = false
        micMonitorLoopback = false
        startedForTestOnly = false
        lastInputLevel = 0f
        onLocalVoiceActivity(false, false)

        stopCaptureOnly()

        try { playThread?.interrupt() } catch (_: Throwable) {}
        playThread = null
        try {
            audioTrack?.stop()
            audioTrack?.release()
        } catch (_: Throwable) {}
        audioTrack = null
        speakers.clear()
    }

    /**
     * Enqueues a decoded incoming voice packet (server already filtered radio frequencies).
     * Applies safety-net anti-echo deduplication prioritizing PROXIMITY over RADIO within
     * a 32-sequence modular ring / ~150 ms timestamp window, plus per-peer mute & loopback guard.
     */
    fun enqueueRemoteVoice(
        senderId: String,
        levelId: Int,
        x: Float,
        z: Float,
        isRadio: Boolean,
        alsoOnRadio: Boolean,
        senderInAnomaly: Boolean,
        pcmBytes: ByteArray,
        seq: Int = -1,
        timestampMs: Long = System.currentTimeMillis()
    ) {
        if (!running.get()) return
        val isLocalTest = senderId == "_local_test_"
        if (!isLocalTest) {
            // Never play our own audio back (no loopback)
            if (localPlayerId.isNotEmpty() && senderId == localPlayerId) return
            // Respect quick individual mute (even inside open frequencies)
            if (mutedPeerIds.contains(senderId)) return
        }

        if (isRadio) {
            if (!hasRadioItem || !radioEnabled) return
        } else {
            if (levelId != listenerLevelId) return
            val dx = x - listenerX
            val dz = z - listenerZ
            val maxR = PROXIMITY_HYSTERESIS_EXIT + 2f
            if (dx * dx + dz * dz > maxR * maxR) return
        }

        val sampleCount = (pcmBytes.size / 2).coerceAtMost(FRAME_SAMPLES)
        if (sampleCount <= 0) return
        val samples = ShortArray(FRAME_SAMPLES)
        val bb = ByteBuffer.wrap(pcmBytes).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until sampleCount) {
            samples[i] = bb.short
        }

        val q = speakers.getOrPut(senderId) { SpeakerQueue(senderId) }
        val now = System.currentTimeMillis()
        val normSeq = if (seq >= 0) seq and 0xFFFF else -1

        // Safety-net deduplication: modular seq distance + timestamp window
        var discardAsDuplicate = false
        synchronized(q.frames) {
            if (!isLocalTest && normSeq >= 0) {
                for (entry in q.dedupRing) {
                    if (entry.seq < 0) continue
                    val dtMs = abs(timestampMs - entry.timestampMs)
                    val sameSeq = seqModularDistance(normSeq, entry.seq) == 0
                    val nearInTime = dtMs <= DEDUP_COLLISION_MS
                    if (sameSeq || (nearInTime && entry.wasProximity != !isRadio && dtMs <= DEDUP_TIME_WINDOW_MS)) {
                        if (isRadio && entry.wasProximity) {
                            // PROXIMITY already arrived -> discard duplicate RADIO frame
                            discardAsDuplicate = true
                            break
                        } else if (!isRadio && !entry.wasProximity && sameSeq) {
                            // PROXIMITY arrived after RADIO -> remove queued RADIO duplicate
                            q.frames.removeAll { it.isRadio && it.seq == entry.seq }
                            entry.wasProximity = true
                        }
                    }
                }
                if (!discardAsDuplicate) {
                    val slot = q.dedupRing[q.dedupCursor]
                    slot.seq = normSeq
                    slot.timestampMs = timestampMs
                    slot.wasProximity = !isRadio
                    q.dedupCursor = (q.dedupCursor + 1) % DEDUP_RING_SIZE
                }
            }
            if (discardAsDuplicate) return

            // Subtle RX walkie-talkie click when starting a new radio burst (or alsoOnRadio)
            val isRadioActivity = isRadio || alsoOnRadio
            if (isRadioActivity && (!q.lastRadioBurstActive || now - q.lastActiveMs > 450L)) {
                playPttClick(isOpen = true)
            }
            q.lastRadioBurstActive = isRadioActivity
            q.lastActiveMs = now
            q.lastIsRadio = isRadio
            q.lastAlsoOnRadio = alsoOnRadio

            if (q.frames.size > 10) {
                q.frames.removeFirst() // Cap jitter buffer latency (~300 ms max)
            }
            q.frames.addLast(
                QueuedFrame(
                    samples = samples,
                    levelId = levelId,
                    x = x,
                    z = z,
                    isRadio = isRadio,
                    alsoOnRadio = alsoOnRadio,
                    senderInAnomaly = senderInAnomaly,
                    seq = normSeq,
                    timestampMs = timestampMs
                )
            )
        }
    }

    fun getActiveSpeakers(nameLookup: (String) -> String): List<ActiveSpeakerInfo> {
        val now = System.currentTimeMillis()
        val result = ArrayList<ActiveSpeakerInfo>()
        for ((id, q) in speakers) {
            if (id == "_local_test_") continue
            if (mutedPeerIds.contains(id)) continue
            if (now - q.lastActiveMs < 420L) {
                result.add(
                    ActiveSpeakerInfo(
                        id = id,
                        name = nameLookup(id),
                        isRadio = q.lastIsRadio,
                        alsoOnRadio = q.lastAlsoOnRadio
                    )
                )
            }
        }
        return result
    }

    @SuppressLint("MissingPermission")
    private fun startCaptureLoop() {
        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(FRAME_BYTES * 2)

        // With echo cancel enabled, prioritize VOICE_COMMUNICATION so Android's HAL AEC reference
        // subtracts speaker audio (game SFX + remote players) before the mic frame reaches Kotlin.
        val echoCancelOn = micEchoCancel
        val sourceOrder = if (echoCancelOn) {
            intArrayOf(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                MediaRecorder.AudioSource.MIC
            )
        } else {
            when (micSourceMode) {
                1 -> intArrayOf(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    MediaRecorder.AudioSource.MIC,
                    MediaRecorder.AudioSource.VOICE_COMMUNICATION
                )
                2 -> intArrayOf(
                    MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                    MediaRecorder.AudioSource.MIC,
                    MediaRecorder.AudioSource.VOICE_RECOGNITION
                )
                else -> intArrayOf(
                    MediaRecorder.AudioSource.MIC,
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    MediaRecorder.AudioSource.VOICE_COMMUNICATION
                )
            }
        }
        var recorder: AudioRecord? = null
        for (src in sourceOrder) {
            val candidate = try {
                AudioRecord(
                    src,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuf
                )
            } catch (_: Throwable) {
                null
            }
            if (candidate != null && candidate.state == AudioRecord.STATE_INITIALIZED) {
                recorder = candidate
                break
            } else {
                try { candidate?.release() } catch (_: Throwable) {}
            }
        }
        val activeRecorder = recorder ?: return
        audioRecord = activeRecorder

        val sessionId = activeRecorder.audioSessionId
        try {
            if (AutomaticGainControl.isAvailable()) {
                // Disable AGC when echo cancellation is active so silence never pumps up game noise.
                agc = AutomaticGainControl.create(sessionId)?.apply { enabled = !echoCancelOn }
            }
        } catch (_: Throwable) {}
        try {
            if (NoiseSuppressor.isAvailable()) {
                noiseSuppressor = NoiseSuppressor.create(sessionId)?.apply { enabled = true }
            }
        } catch (_: Throwable) {}
        try {
            if (AcousticEchoCanceler.isAvailable()) {
                echoCanceler = AcousticEchoCanceler.create(sessionId)?.apply { enabled = echoCancelOn }
            }
        } catch (_: Throwable) {}

        val thread = Thread({
            val pcmBuf = ByteArray(FRAME_BYTES)
            val filtered = FloatArray(FRAME_SAMPLES)
            var hp1PrevX = 0f
            var hp1PrevY = 0f
            var hp2PrevX = 0f
            var hp2PrevY = 0f
            var lpPrevY = 0f
            var noiseFloorRms = 0.004f
            var gateGain = 0f
            try {
                activeRecorder.startRecording()
                var prevTalking = false
                var prevRadio = false
                while (running.get()) {
                    val read = activeRecorder.read(pcmBuf, 0, FRAME_BYTES)
                    if (read <= 0) continue

                    val pttActive = radioPttHeld && hasRadioItem && radioEnabled
                    val testing = micTestActive
                    val wantCapture = pttActive || micEnabled || testing
                    updateCommunicationAudioMode(wantCapture && micEchoCancel)
                    if (!wantCapture) {
                        vadHangover = 0
                        lastInputLevel = 0f
                        gateGain = 0f
                        if (prevTalking) {
                            prevTalking = false
                            prevRadio = false
                            onLocalVoiceActivity(false, false)
                        }
                        continue
                    }

                    val sampleCount = read / 2
                    val curGain = micGain.coerceIn(1.0f, 8.0f)
                    val useVoiceFilter = micEchoCancel
                    var sumSq = 0.0
                    // Voice-band filter: 2-stage cascaded HPF (~220 Hz, -12 dB/oct) kills 60/120 Hz lamp hum
                    // & concrete rumble; gentle LPF (~3.8 kHz) trims VHS static hiss & water drips.
                    for (idx in 0 until sampleCount) {
                        val bi = idx * 2
                        val lo = pcmBuf[bi].toInt() and 0xFF
                        val hi = pcmBuf[bi + 1].toInt()
                        val raw = ((hi shl 8) or lo).toShort() / 32768f
                        val band = if (useVoiceFilter) {
                            val hp1 = 0.92f * (hp1PrevY + raw - hp1PrevX)
                            hp1PrevX = raw
                            hp1PrevY = hp1
                            val hp2 = 0.92f * (hp2PrevY + hp1 - hp2PrevX)
                            hp2PrevX = hp1
                            hp2PrevY = hp2
                            val lp = lpPrevY + 0.56f * (hp2 - lpPrevY)
                            lpPrevY = lp
                            lp
                        } else {
                            val hp1 = 0.94f * (hp1PrevY + raw - hp1PrevX)
                            hp1PrevX = raw
                            hp1PrevY = hp1
                            hp1
                        }
                        filtered[idx] = band
                        sumSq += (band * band).toDouble()
                    }
                    val postFilterRms = if (sampleCount > 0) sqrt(sumSq / sampleCount).toFloat() else 0f
                    val boostedRms = (postFilterRms * curGain).coerceIn(0f, 1f)
                    lastInputLevel = boostedRms

                    // Adaptive noise floor tracking steady game ambient / speaker bleed
                    val baseThreshold = micVadThreshold.coerceIn(0.002f, 0.04f)
                    if (useVoiceFilter) {
                        if (postFilterRms < noiseFloorRms) {
                            noiseFloorRms = noiseFloorRms * 0.75f + postFilterRms * 0.25f
                        } else if (postFilterRms < baseThreshold * 2.4f && vadHangover == 0) {
                            noiseFloorRms = noiseFloorRms * 0.97f + postFilterRms * 0.03f
                        }
                    }
                    val effectiveThreshold = if (useVoiceFilter) {
                        maxOf(baseThreshold, (noiseFloorRms * 2.3f).coerceAtMost(0.038f))
                    } else {
                        baseThreshold
                    }

                    // Voice activity RMS gate evaluated on voice-band filtered signal
                    val transmitting = when {
                        pttActive -> true
                        micAlwaysTransmit && micEnabled -> true
                        micEnabled -> {
                            if (postFilterRms >= effectiveThreshold) {
                                vadHangover = VAD_HANGOVER_FRAMES
                                true
                            } else if (vadHangover > 0) {
                                vadHangover--
                                true
                            } else {
                                false
                            }
                        }
                        else -> false
                    }

                    // Smooth noise-gate envelope silences steady game bleed between words without clicks
                    val gateTarget = if (!useVoiceFilter || transmitting || pttActive || micAlwaysTransmit) 1f else 0f
                    val boosted = ByteArray(read)
                    for (idx in 0 until sampleCount) {
                        val coeff = if (gateTarget > gateGain) 0.08f else 0.012f
                        gateGain += (gateTarget - gateGain) * coeff
                        val driven = filtered[idx] * curGain * gateGain
                        val limited = (driven / (1f + abs(driven) * 0.45f)).coerceIn(-0.98f, 0.98f)
                        val s = (limited * 32767f).toInt().toShort().toInt()
                        val bi = idx * 2
                        boosted[bi] = (s and 0xFF).toByte()
                        boosted[bi + 1] = ((s ushr 8) and 0xFF).toByte()
                    }

                    // Self-monitor loopback while testing inside Ajustes
                    if (testing && micMonitorLoopback) {
                        enqueueRemoteVoice(
                            senderId = "_local_test_",
                            levelId = listenerLevelId,
                            x = listenerX,
                            z = listenerZ,
                            isRadio = false,
                            alsoOnRadio = false,
                            senderInAnomaly = false,
                            pcmBytes = boosted
                        )
                    }

                    if (pttActive != prevRadio) {
                        playPttClick(isOpen = pttActive)
                    }
                    if (transmitting != prevTalking || pttActive != prevRadio) {
                        prevTalking = transmitting
                        prevRadio = pttActive
                        onLocalVoiceActivity(transmitting, pttActive)
                    }

                    if (transmitting && !startedForTestOnly) {
                        val seq = (sequence++) and 0xFFFF
                        onSendVoiceFrame(boosted, pttActive, seq, System.currentTimeMillis())
                    }
                }
            } catch (_: Throwable) {
            } finally {
                updateCommunicationAudioMode(false)
                onLocalVoiceActivity(false, false)
            }
        }, "BackroomsVoiceRec").apply { isDaemon = true }
        recordThread = thread
        thread.start()
    }

    private fun startPlaybackMixer() {
        val minBuf = AudioTrack.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_STEREO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(FRAME_BYTES * 4)

        val track = try {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                        .build()
                )
                .setBufferSizeInBytes(minBuf)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        } catch (_: Throwable) {
            return
        }
        try {
            track.setVolume(AudioTrack.getMaxVolume())
        } catch (_: Throwable) {}
        audioTrack = track

        val thread = Thread({
            try {
                track.play()
                val frameBytesLen = FRAME_SAMPLES * 4
                val bb = ByteBuffer.wrap(outBytes).order(ByteOrder.LITTLE_ENDIAN)
                while (running.get()) {
                    var anyMixed = false
                    mixLeft.fill(0f)
                    mixRight.fill(0f)

                    val now = System.currentTimeMillis()
                    for ((id, q) in speakers) {
                        val frame = synchronized(q.frames) {
                            if (q.frames.isNotEmpty()) q.frames.removeFirst() else null
                        }
                        if (frame == null) {
                            if (now - q.lastActiveMs > 4000L) {
                                speakers.remove(id)
                            }
                            continue
                        }
                        anyMixed = true
                        mixSpeakerFrame(q, frame)
                    }

                    // Mix synthesized PTT click if active
                    val click = pendingClickSamples
                    if (click != null) {
                        anyMixed = true
                        for (i in 0 until FRAME_SAMPLES) {
                            if (clickCursor >= click.size) {
                                pendingClickSamples = null
                                break
                            }
                            val s = click[clickCursor++] / 32768f
                            mixLeft[i] += s
                            mixRight[i] += s
                        }
                    }

                    if (!anyMixed) {
                        // Gentle sleep saves CPU when nobody is speaking.
                        Thread.sleep(15)
                        continue
                    }

                    bb.clear()
                    for (i in 0 until FRAME_SAMPLES) {
                        val l = (mixLeft[i].coerceIn(-1f, 1f) * 32767f).toInt().toShort()
                        val r = (mixRight[i].coerceIn(-1f, 1f) * 32767f).toInt().toShort()
                        bb.putShort(l)
                        bb.putShort(r)
                    }
                    track.write(outBytes, 0, frameBytesLen)
                }
            } catch (_: Throwable) {
            }
        }, "BackroomsVoiceMix").apply { isDaemon = true }
        playThread = thread
        thread.start()
    }

    private fun mixSpeakerFrame(q: SpeakerQueue, frame: QueuedFrame) {
        if (frame.isRadio) {
            // Walkie-talkie bandpass + distance/level/anomaly/entity interference helper
            val dx = frame.x - listenerX
            val dz = frame.z - listenerZ
            val dist = sqrt(dx * dx + dz * dz)
            val entityNear = ((18f - entityDistanceToListener) / 18f).coerceIn(0f, 1f)
            val staticLevel = computeRadioStaticLevel(
                distance = dist,
                sameLevel = frame.levelId == listenerLevelId,
                inAnomaly = listenerInAnomaly || frame.senderInAnomaly,
                entityNear = entityNear
            )

            for (i in 0 until FRAME_SAMPLES) {
                val raw = frame.samples[i] / 32768f
                // Simple 1-pole high-pass (~300 Hz) + low-pass (~3200 Hz) bandpass approximation
                val hp = 0.88f * (q.hpPrevY + raw - q.hpPrevX)
                q.hpPrevX = raw
                q.hpPrevY = hp
                val lp = q.lpPrevY + 0.42f * (hp - q.lpPrevY)
                q.lpPrevY = lp
                // Soft clipping drive for authentic loud walkie-talkie crunch
                val pGain = voicePlaybackGain.coerceIn(1.0f, 6.0f)
                val driven = lp * (pGain * 0.92f)
                val clipped = driven / (1f + abs(driven) * 0.50f)
                val noise = (rng.nextFloat() * 2f - 1f) * staticLevel
                val sample = (clipped * 0.96f + noise).coerceIn(-0.98f, 0.98f)
                mixLeft[i] += sample
                mixRight[i] += sample
            }
        } else {
            // 3D Proximity Voice: 0–6m = 100%, 6–24m gentle falloff (pow 1.2), user-tunable boost + soft limiter.
            if (frame.levelId != listenerLevelId) return
            val dx = frame.x - listenerX
            val dz = frame.z - listenerZ
            val dist = sqrt(dx * dx + dz * dz)
            if (dist >= PROXIMITY_HYSTERESIS_EXIT) return

            val gain = if (dist <= FULL_VOL_DIST) {
                1.0f
            } else {
                val t = ((dist - FULL_VOL_DIST) / (MAX_HEAR_DIST - FULL_VOL_DIST)).coerceIn(0f, 1f)
                (1f - t).toDouble().pow(1.2).toFloat()
            }

            // Right vector of local player camera: (cos yaw, sin yaw)
            val rx = cos(listenerYawRad)
            val rz = sin(listenerYawRad)
            val panDot = if (dist > 0.25f) ((dx * rx + dz * rz) / dist).coerceIn(-1f, 1f) else 0f
            // Gentler stereo pan keeps voices audible in both ears on phone speakers
            val leftVol = gain * ((1f - panDot * 0.40f).coerceIn(0.50f, 1.0f))
            val rightVol = gain * ((1f + panDot * 0.40f).coerceIn(0.50f, 1.0f))
            val pGain = voicePlaybackGain.coerceIn(1.0f, 6.0f)
            // Moderate distance-scaled concrete echo: subtle close up (0.14), richer across the hall (0.40)
            val echoDistT = ((dist - 2.0f) / (MAX_HEAR_DIST - 2.0f)).coerceIn(0f, 1f)
            val echoWet = 0.14f + echoDistT * 0.26f
            val eBuf = q.echoBuf
            val eLen = eBuf.size
            val tap1 = 1152 // ~72 ms early wall reflection
            val tap2 = 2048 // ~128 ms mid concrete reflection
            val tap3 = 2912 // ~182 ms trailing slapback

            for (i in 0 until FRAME_SAMPLES) {
                val raw = frame.samples[i] / 32768f
                val boosted = raw * pGain
                val dry = (boosted / (1f + abs(boosted) * 0.50f)).coerceIn(-0.98f, 0.98f)

                val cur = q.echoCursor
                var i1 = cur - tap1; if (i1 < 0) i1 += eLen
                var i2 = cur - tap2; if (i2 < 0) i2 += eLen
                var i3 = cur - tap3; if (i3 < 0) i3 += eLen

                val rawEcho = eBuf[i1] * 0.52f + eBuf[i2] * 0.31f + eBuf[i3] * 0.18f
                // Soft low-pass damping simulating matte concrete wall absorption
                q.echoLp = q.echoLp * 0.52f + rawEcho * 0.48f
                eBuf[cur] = (dry + q.echoLp * 0.24f).coerceIn(-0.98f, 0.98f)
                q.echoCursor = (cur + 1) % eLen

                val withEcho = (dry * (1f - echoWet * 0.18f) + q.echoLp * echoWet).coerceIn(-0.98f, 0.98f)
                mixLeft[i] += withEcho * leftVol
                mixRight[i] += withEcho * rightVol
            }
        }
    }

    private fun computeRmsNormalized(buf: ByteArray, length: Int): Float {
        val count = length / 2
        if (count <= 0) return 0f
        var sumSq = 0.0
        var i = 0
        while (i + 1 < length) {
            val lo = buf[i].toInt() and 0xFF
            val hi = buf[i + 1].toInt()
            val sample = ((hi shl 8) or lo).toShort() / 32768.0
            sumSq += sample * sample
            i += 2
        }
        return sqrt(sumSq / count).toFloat()
    }
}
