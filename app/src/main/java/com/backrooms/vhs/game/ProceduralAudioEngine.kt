package com.backrooms.vhs.game

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/**
 * Pure Kotlin procedural AudioTrack synthesizer generating:
 * - Continuous fluorescent light hum (60 Hz + 120 Hz + subtle buzz)
 * - Dynamic VHS static hiss scaled by sanity loss and entity proximity
 * - Rhythmic muffled footsteps synced to player movement
 * - One-shot foley bursts for dismantling, crafting, and level transitions
 */
class ProceduralAudioEngine {
    private val sampleRate = 22050
    private var thread: Thread? = null

    @Volatile
    private var running = false

    @Volatile
    var enabled = true

    @Volatile
    var masterVolume = 0.65f

    @Volatile
    var baseHumFreq = 60f

    @Volatile
    var staticIntensity = 0.08f

    @Volatile
    var entityProximity = 0f

    @Volatile
    var isWalking = false

    @Volatile
    var isPaused = true

    @Volatile
    var voiceDucking = false

    @Volatile
    var activeLevelId = 0

    @Volatile
    var level1PowerOrdinal = 0 // 0=LIGHT_ON, 1=FLICKER, 2=BLACKOUT

    @Volatile
    private var burstType = 0 // 1=pickup/dismantle, 2=craft, 3=damage, 4=noclip

    @Volatile
    private var burstSamplesLeft = 0

    fun triggerDismantleSound() {
        burstType = 1
        burstSamplesLeft = sampleRate / 6
    }

    fun triggerCraftSound() {
        burstType = 2
        burstSamplesLeft = sampleRate / 5
    }

    fun triggerDamageSound() {
        burstType = 3
        burstSamplesLeft = sampleRate / 3
    }

    fun triggerTransitionSound() {
        burstType = 4
        burstSamplesLeft = (sampleRate * 0.9f).toInt()
    }

    fun triggerDoorSound() {
        burstType = 5
        burstSamplesLeft = sampleRate / 5
    }

    @Volatile
    var isSprayingExtinguisher = false

    fun triggerExtinguisherSound() {
        burstType = 6
        burstSamplesLeft = (sampleRate * 0.85f).toInt()
    }

    fun triggerCanClatter() {
        burstType = 7
        burstSamplesLeft = (sampleRate * 0.35f).toInt()
    }

    fun triggerEmptyContainerSound() {
        burstType = 8
        burstSamplesLeft = (sampleRate * 0.18f).toInt()
    }

    fun start() {
        if (running) return
        running = true
        thread = Thread({
            runAudioLoop()
        }, "BackroomsAudioThread").apply {
            isDaemon = true
            start()
        }
    }

    fun stop() {
        running = false
        try {
            thread?.join(400)
        } catch (_: InterruptedException) {
        }
        thread = null
    }

    private fun runAudioLoop() {
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(2048)

        val track = try {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(minBuf)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        } catch (_: Throwable) {
            return
        }

        try {
            track.play()
        } catch (_: Throwable) {
            track.release()
            return
        }

        val chunkSamples = 512
        val buffer = ShortArray(chunkSamples)
        val rng = Random(42)
        var phase1 = 0.0
        var phase2 = 0.0
        var phaseLfo = 0.0
        var stepTimer = 0
        var stepEnv = 0.0f
        var filteredNoise = 0.0f
        var ventNoise = 0.0f
        var ventLfoPhase = 0.0
        var cavernPhase = 0.0
        var dronePhase = 0.0
        var dripCountdown = (sampleRate * 1.4f).toInt()
        var dripEnv = 0.0f
        var dripPhase = 0.0
        var dripFreq = 980.0
        var buzzTimer = 0.0f
        var smoothedDuck = 1.0f

        while (running) {
            val active = enabled && !isPaused
            val duckTarget = if (voiceDucking) 0.28f else 1.0f
            val baseVol = masterVolume.coerceIn(0f, 1f)
            val humFreq = baseHumFreq.toDouble()
            val stat = staticIntensity.coerceIn(0f, 1f)
            val prox = entityProximity.coerceIn(0f, 1f)
            val isL1 = activeLevelId == 1
            val l1Power = level1PowerOrdinal

            for (i in 0 until chunkSamples) {
                if (!active) {
                    buffer[i] = 0
                    continue
                }

                val white = rng.nextFloat() * 2f - 1f
                filteredNoise = filteredNoise * 0.72f + white * 0.28f

                val ambientSample: Double
                if (isL1) {
                    // 1a. Level 1 electric lamp hum modulated strictly by powerState
                    val lampAmp = when (l1Power) {
                        2 -> 0.0 // BLACKOUT -> silent fixtures
                        1 -> {   // FLICKER -> intermittent buzz/sputter
                            buzzTimer += 1f / sampleRate
                            if (sin(buzzTimer * 15.0) > -0.25) 0.075 else 0.012
                        }
                        else -> 0.068 // LIGHT_ON -> steady subtle industrial ballast hum
                    }
                    val humL1 = (sin(phase1) * 0.85 + sin(phase2) * 0.45) * lampAmp

                    // 1b. Industrial ventilation rumble (very low band-limited noise + slow breathing LFO)
                    ventNoise = ventNoise * 0.968f + white * 0.032f
                    val ventLfo = 0.72 + 0.28 * sin(ventLfoPhase)
                    ventLfoPhase += 2.0 * PI * 0.14 / sampleRate
                    if (ventLfoPhase > 2.0 * PI) ventLfoPhase -= 2.0 * PI
                    val ventSample = ventNoise * 0.42 * ventLfo

                    // 1c. Deep concrete hall echo/cavern resonance (38 Hz + 57 Hz subtle bed)
                    val cavern = (sin(cavernPhase) * 0.042 + sin(cavernPhase * 1.5) * 0.020)
                    cavernPhase += 2.0 * PI * 38.0 / sampleRate
                    if (cavernPhase > 2.0 * PI) cavernPhase -= 2.0 * PI

                    // 1d. Distant resonant water drips with natural pitch sweep
                    dripCountdown--
                    if (dripCountdown <= 0) {
                        dripCountdown = (sampleRate * (1.25f + rng.nextFloat() * 2.85f)).toInt()
                        dripEnv = 0.18f + rng.nextFloat() * 0.12f
                        dripFreq = 720.0 + rng.nextDouble() * 520.0
                        dripPhase = 0.0
                    }
                    var dripSample = 0.0
                    if (dripEnv > 0.001f) {
                        dripSample = sin(dripPhase) * dripEnv
                        dripPhase += 2.0 * PI * dripFreq / sampleRate
                        dripFreq *= 0.99972 // slight downward pitch tail like echoing drop in concrete
                        dripEnv *= 0.9983f
                    }

                    ambientSample = humL1 + ventSample + cavern + dripSample + filteredNoise * (0.02f + stat * 0.20f)
                } else {
                    // Classic Level 0 fluorescent ballast hum (60 Hz fundamental + 120 Hz harmonic + slow pulse)
                    val lfo = 0.85 + 0.15 * sin(phaseLfo)
                    val hum = (sin(phase1) * 0.11 + sin(phase2) * 0.055) * lfo
                    val staticSample = filteredNoise * (0.04f + stat * 0.26f)
                    ambientSample = hum + staticSample
                }

                phase1 += 2.0 * PI * humFreq / sampleRate
                phase2 += 2.0 * PI * (humFreq * 2.0) / sampleRate
                phaseLfo += 2.0 * PI * 0.35 / sampleRate
                if (phase1 > 2.0 * PI) phase1 -= 2.0 * PI
                if (phase2 > 2.0 * PI) phase2 -= 2.0 * PI
                if (phaseLfo > 2.0 * PI) phaseLfo -= 2.0 * PI

                // 3. Entity proximity dread drone (low detuned dissonance)
                var drone = 0.0
                if (prox > 0.05f) {
                    drone = sin(dronePhase) * prox * 0.22
                    dronePhase += 2.0 * PI * (42.0 + prox * 28.0) / sampleRate
                    if (dronePhase > 2.0 * PI) dronePhase -= 2.0 * PI
                }

                // 4. Muffled footsteps synced to movement
                var stepSample = 0.0f
                if (isWalking) {
                    stepTimer++
                    if (stepTimer >= (sampleRate * 0.46f).toInt()) {
                        stepTimer = 0
                        stepEnv = 0.42f
                    }
                } else {
                    stepTimer = (sampleRate * 0.32f).toInt()
                }
                if (stepEnv > 0.001f) {
                    stepSample = (filteredNoise * 0.7f + sin(phase1 * 0.9).toFloat() * 0.3f) * stepEnv
                    stepEnv *= 0.9965f
                }

                // 5. One-shot foley bursts
                var burstSample = 0.0f
                if (burstSamplesLeft > 0) {
                    val b = burstType
                    burstSample = when (b) {
                        1 -> white * 0.24f * (burstSamplesLeft / (sampleRate / 6f))
                        2 -> sin(burstSamplesLeft * 0.14).toFloat() * 0.16f
                        3 -> (white * 0.45f + sin(burstSamplesLeft * 0.05).toFloat() * 0.35f) * 0.65f
                        4 -> (white * 0.50f) * (burstSamplesLeft / (sampleRate * 0.9f))
                        5 -> (sin(burstSamplesLeft * 0.04).toFloat() * 0.22f + filteredNoise * 0.18f) * (burstSamplesLeft / (sampleRate / 5f))
                        6 -> (white * 0.36f + filteredNoise * 0.22f) * (burstSamplesLeft / (sampleRate * 0.85f))
                        7 -> (sin(burstSamplesLeft * 0.38).toFloat() * 0.28f + white * 0.25f) * (burstSamplesLeft / (sampleRate * 0.35f))
                        8 -> {
                            // Short hollow dusty knock for empty Level 0 containers
                            val env = (burstSamplesLeft / (sampleRate * 0.18f)).coerceIn(0f, 1f)
                            (sin(burstSamplesLeft * 0.055).toFloat() * 0.24f + filteredNoise * 0.16f) * env * env
                        }
                        else -> 0f
                    }
                    burstSamplesLeft--
                }

                // 5b. Continuous pressurized extinguisher smoke hiss while held
                val spraySample = if (isSprayingExtinguisher) {
                    (white * 0.26f + filteredNoise * 0.24f)
                } else {
                    0f
                }
                burstSample += spraySample

                val duckCoeff = if (duckTarget < smoothedDuck) 0.0028f else 0.0007f
                smoothedDuck += (duckTarget - smoothedDuck) * duckCoeff
                val vol = (baseVol * smoothedDuck).coerceIn(0f, 1f)
                val mix = (ambientSample + drone + stepSample + burstSample) * vol
                val clamped = mix.coerceIn(-0.95, 0.95)
                buffer[i] = (clamped * 32767.0).toInt().toShort()
            }

            try {
                track.write(buffer, 0, chunkSamples)
            } catch (_: Throwable) {
                break
            }
        }

        try {
            track.stop()
        } catch (_: Throwable) {
        }
        track.release()
    }
}
