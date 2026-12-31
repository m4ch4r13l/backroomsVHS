package com.backrooms.vhs.game

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/**
 * Pure Kotlin stereo procedural AudioTrack synthesizer generating:
 * - Continuous fluorescent light hum (Level 0) / industrial concrete bed (Level 1)
 * - Dynamic VHS static hiss scaled by sanity loss and entity proximity
 * - Positional stereo Howler (Bacteria) vocalizations (distant PATROL howls, INVESTIGATE echoes,
 *   intense CHASE dread/screeches, BLINDED recoil shrieks)
 * - Local Sanity Hallucination stereo audio cues (false footsteps, whispers, distorted echoes)
 * - One-shot foley bursts for dismantling, crafting, damage, doors, cans, and extinguisher spray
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
    var entityPan = 0f // -1 = left, 0 = center, +1 = right

    @Volatile
    var entityChasing = false

    @Volatile
    var isWalking = false

    @Volatile
    var isWalkingInPuddle = false

    @Volatile
    var isPaused = true

    @Volatile
    var voiceDucking = false

    @Volatile
    var activeLevelId = 0

    @Volatile
    var level1PowerOrdinal = 0 // 0=LIGHT_ON, 1=FLICKER, 2=BLACKOUT

    @Volatile
    private var burstType = 0 // 1=pickup/dismantle, 2=craft, 3=damage, 4=noclip, 5=door, 6=ext, 7=can, 8=empty, 9=puddleSplash, 10=powerDown, 11=powerUp, 12=trade, 13=doorBang

    @Volatile
    private var burstSamplesLeft = 0

    // Positional Howler vocalization voice
    @Volatile
    private var howlerVoiceType = 0 // 1=patrol howl, 2=investigate echo, 3=chase screech, 4=blinded shriek

    @Volatile
    private var howlerVoiceSamplesLeft = 0

    @Volatile
    private var howlerVoiceTotalSamples = 1

    @Volatile
    private var howlerVoicePan = 0f

    @Volatile
    private var howlerVoiceGain = 0f

    // Positional Sanity Hallucination voice (100% local)
    @Volatile
    private var hallVoiceType = 0 // 1=false footsteps, 2=whisper, 3=distorted echo

    @Volatile
    private var hallVoiceSamplesLeft = 0

    @Volatile
    private var hallVoiceTotalSamples = 1

    @Volatile
    private var hallVoicePan = 0f

    @Volatile
    private var hallVoiceGain = 0f

    @Volatile
    var isSprayingExtinguisher = false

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

    fun triggerPuddleSplash(intensity: Float = 0.7f) {
        burstType = 9
        burstSamplesLeft = (sampleRate * (0.22f + intensity.coerceIn(0f, 1f) * 0.16f)).toInt()
    }

    fun triggerPowerTransition(toOrdinal: Int) {
        burstType = if (toOrdinal == 2) 10 else 11
        burstSamplesLeft = (sampleRate * 0.65f).toInt()
    }

    fun triggerTradeSound() {
        burstType = 12
        burstSamplesLeft = (sampleRate * 0.28f).toInt()
    }

    fun triggerDoorBangSound() {
        burstType = 13
        burstSamplesLeft = (sampleRate * 0.32f).toInt()
    }

    fun triggerLevel1EntityCue(kindOrdinal: Int, isChaseOrStun: Boolean, pan: Float, gain: Float) {
        // Reuse positional voice channel with distinct species-appropriate timbre
        val len = (sampleRate * (if (isChaseOrStun) 0.95f else 1.35f)).toInt()
        howlerVoicePan = pan.coerceIn(-1f, 1f)
        howlerVoiceGain = gain.coerceIn(0.10f, 0.85f)
        howlerVoiceTotalSamples = len
        howlerVoiceType = when {
            kindOrdinal == 2 && isChaseOrStun -> 3 // Hound aggressive lunge/yelp
            kindOrdinal == 3 && isChaseOrStun -> 4 // Smiler hiss/repel
            kindOrdinal == 1 && isChaseOrStun -> 3 // Skin-Stealer ambush screech
            else -> 2                              // Subtle eerie echo/whisper
        }
        howlerVoiceSamplesLeft = len
    }

    // --- Positional Howler vocalizations ---

    fun triggerHowlerPatrolHowl(pan: Float, gain: Float) {
        val len = (sampleRate * 1.95f).toInt()
        howlerVoicePan = pan.coerceIn(-1f, 1f)
        howlerVoiceGain = gain.coerceIn(0.08f, 0.85f)
        howlerVoiceTotalSamples = len
        howlerVoiceType = 1
        howlerVoiceSamplesLeft = len
    }

    fun triggerHowlerInvestigateEcho(pan: Float, gain: Float) {
        val len = (sampleRate * 1.25f).toInt()
        howlerVoicePan = pan.coerceIn(-1f, 1f)
        howlerVoiceGain = gain.coerceIn(0.10f, 0.75f)
        howlerVoiceTotalSamples = len
        howlerVoiceType = 2
        howlerVoiceSamplesLeft = len
    }

    fun triggerHowlerChaseScreech(pan: Float, gain: Float) {
        val len = (sampleRate * 0.95f).toInt()
        howlerVoicePan = pan.coerceIn(-1f, 1f)
        howlerVoiceGain = gain.coerceIn(0.20f, 0.95f)
        howlerVoiceTotalSamples = len
        howlerVoiceType = 3
        howlerVoiceSamplesLeft = len
    }

    fun triggerHowlerBlindedShriek(pan: Float, gain: Float) {
        val len = (sampleRate * 1.15f).toInt()
        howlerVoicePan = pan.coerceIn(-1f, 1f)
        howlerVoiceGain = gain.coerceIn(0.18f, 0.88f)
        howlerVoiceTotalSamples = len
        howlerVoiceType = 4
        howlerVoiceSamplesLeft = len
    }

    // --- Local Sanity Hallucination cues ---

    fun triggerHallucinationFootsteps(pan: Float, gain: Float) {
        val len = (sampleRate * 2.15f).toInt()
        hallVoicePan = pan.coerceIn(-1f, 1f)
        hallVoiceGain = gain.coerceIn(0.08f, 0.65f)
        hallVoiceTotalSamples = len
        hallVoiceType = 1
        hallVoiceSamplesLeft = len
    }

    fun triggerHallucinationWhisper(pan: Float, gain: Float) {
        val len = (sampleRate * 2.4f).toInt()
        hallVoicePan = pan.coerceIn(-1f, 1f)
        hallVoiceGain = gain.coerceIn(0.08f, 0.65f)
        hallVoiceTotalSamples = len
        hallVoiceType = 2
        hallVoiceSamplesLeft = len
    }

    fun triggerHallucinationEcho(pan: Float, gain: Float) {
        val len = (sampleRate * 1.55f).toInt()
        hallVoicePan = pan.coerceIn(-1f, 1f)
        hallVoiceGain = gain.coerceIn(0.10f, 0.72f)
        hallVoiceTotalSamples = len
        hallVoiceType = 3
        hallVoiceSamplesLeft = len
    }

    fun stopAllHallucinationAudio() {
        hallVoiceSamplesLeft = 0
        hallVoiceType = 0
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
            AudioFormat.CHANNEL_OUT_STEREO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)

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
            track.play()
        } catch (_: Throwable) {
            track.release()
            return
        }

        val chunkFrames = 512
        val buffer = ShortArray(chunkFrames * 2) // Stereo interleaved L/R
        val rng = Random(42)
        var phase1 = 0.0
        var phase2 = 0.0
        var phaseLfo = 0.0
        var stepTimer = 0
        var stepEnv = 0.0f
        var filteredNoise = 0.0f
        var bandNoise = 0.0f
        var ventNoise = 0.0f
        var ventLfoPhase = 0.0
        var cavernPhase = 0.0
        var dronePhase = 0.0
        var dronePhase2 = 0.0
        var howlPhase1 = 0.0
        var howlPhase2 = 0.0
        var hallPhase = 0.0
        var dripCountdown = (sampleRate * 1.4f).toInt()
        var dripEnv = 0.0f
        var dripPhase = 0.0
        var dripFreq = 980.0
        var buzzTimer = 0.0f
        var smoothedDuck = 1.0f
        var trackPaused = false

        while (running) {
            val active = enabled && !isPaused
            if (!active) {
                if (!trackPaused) {
                    try {
                        track.pause()
                        track.flush()
                    } catch (_: Throwable) {
                    }
                    trackPaused = true
                }
                try {
                    Thread.sleep(60L)
                } catch (_: InterruptedException) {
                    break
                }
                continue
            }
            if (trackPaused) {
                try {
                    track.play()
                } catch (_: Throwable) {
                    break
                }
                trackPaused = false
            }

            val duckTarget = if (voiceDucking) 0.28f else 1.0f
            val baseVol = masterVolume.coerceIn(0f, 1f)
            val humFreq = baseHumFreq.toDouble()
            val stat = staticIntensity.coerceIn(0f, 1f)
            val prox = entityProximity.coerceIn(0f, 1f)
            val ePan = entityPan.coerceIn(-1f, 1f)
            val chasing = entityChasing
            val isL1 = activeLevelId == 1
            val l1Power = level1PowerOrdinal

            val eGainL = ((1f - ePan) * 0.5f).coerceIn(0.18f, 1.0f)
            val eGainR = ((1f + ePan) * 0.5f).coerceIn(0.18f, 1.0f)

            for (i in 0 until chunkFrames) {

                val white = rng.nextFloat() * 2f - 1f
                filteredNoise = filteredNoise * 0.72f + white * 0.28f
                bandNoise = bandNoise * 0.86f + (white - filteredNoise) * 0.35f

                val ambientSample: Double
                if (isL1) {
                    val lampAmp = when (l1Power) {
                        2 -> 0.0
                        1 -> {
                            buzzTimer += 1f / sampleRate
                            if (sin(buzzTimer * 15.0) > -0.25) 0.075 else 0.012
                        }
                        else -> 0.068
                    }
                    val humL1 = (sin(phase1) * 0.85 + sin(phase2) * 0.45) * lampAmp
                    ventNoise = ventNoise * 0.968f + white * 0.032f
                    val ventLfo = 0.72 + 0.28 * sin(ventLfoPhase)
                    ventLfoPhase += 2.0 * PI * 0.14 / sampleRate
                    if (ventLfoPhase > 2.0 * PI) ventLfoPhase -= 2.0 * PI
                    val ventSample = ventNoise * 0.42 * ventLfo

                    val cavern = (sin(cavernPhase) * 0.042 + sin(cavernPhase * 1.5) * 0.020)
                    cavernPhase += 2.0 * PI * 38.0 / sampleRate
                    if (cavernPhase > 2.0 * PI) cavernPhase -= 2.0 * PI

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
                        dripFreq *= 0.99972
                        dripEnv *= 0.9983f
                    }

                    ambientSample = humL1 + ventSample + cavern + dripSample + filteredNoise * (0.02f + stat * 0.20f)
                } else {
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

                // 3. Directional entity proximity dread drone (stronger & dissonant in CHASE < 12 m)
                var droneMono = 0.0
                if (prox > 0.04f) {
                    val chaseBoost = if (chasing) 1.55 else 1.0
                    val f1 = 44.0 + prox * (if (chasing) 46.0 else 26.0)
                    val f2 = f1 * (if (chasing) 1.414 else 1.18)
                    val rasp = if (chasing) bandNoise * prox * 0.18 else 0.0
                    droneMono = (sin(dronePhase) * 0.20 + sin(dronePhase2) * 0.12) * prox * chaseBoost + rasp
                    dronePhase += 2.0 * PI * f1 / sampleRate
                    dronePhase2 += 2.0 * PI * f2 / sampleRate
                    if (dronePhase > 2.0 * PI) dronePhase -= 2.0 * PI
                    if (dronePhase2 > 2.0 * PI) dronePhase2 -= 2.0 * PI
                }

                // 4. Muffled player footsteps (wet concrete splash when stepping in Level 1 puddles)
                var stepSample = 0.0f
                val wetStep = isL1 && isWalkingInPuddle
                if (isWalking) {
                    stepTimer++
                    if (stepTimer >= (sampleRate * 0.46f).toInt()) {
                        stepTimer = 0
                        stepEnv = if (wetStep) 0.54f else 0.42f
                    }
                } else {
                    stepTimer = (sampleRate * 0.32f).toInt()
                }
                if (stepEnv > 0.001f) {
                    stepSample = if (wetStep) {
                        (bandNoise * 0.85f + white * 0.25f + sin(phase2 * 2.2).toFloat() * 0.16f) * stepEnv
                    } else {
                        (filteredNoise * 0.7f + sin(phase1 * 0.9).toFloat() * 0.3f) * stepEnv
                    }
                    stepEnv *= if (wetStep) 0.9955f else 0.9965f
                }

                // 5. Center one-shot foley bursts + extinguisher hiss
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
                            val env = (burstSamplesLeft / (sampleRate * 0.18f)).coerceIn(0f, 1f)
                            (sin(burstSamplesLeft * 0.055).toFloat() * 0.24f + filteredNoise * 0.16f) * env * env
                        }
                        9 -> {
                            // Water puddle splash
                            val env = (burstSamplesLeft / (sampleRate * 0.34f)).coerceIn(0f, 1f)
                            (bandNoise * 0.65f + white * 0.30f) * env
                        }
                        10 -> {
                            // Blackout power-down heavy breaker clunk + falling ballast pitch
                            val env = (burstSamplesLeft / (sampleRate * 0.65f)).coerceIn(0f, 1f)
                            (sin(burstSamplesLeft * (0.018 + 0.032 * env)).toFloat() * 0.42f + filteredNoise * 0.24f) * env
                        }
                        11 -> {
                            // Power restore / flicker ballast crackle
                            val env = (burstSamplesLeft / (sampleRate * 0.65f)).coerceIn(0f, 1f)
                            (sin(burstSamplesLeft * 0.045).toFloat() * 0.22f + bandNoise * 0.32f) * env
                        }
                        12 -> {
                            // Barter exchange double tone
                            val env = (burstSamplesLeft / (sampleRate * 0.28f)).coerceIn(0f, 1f)
                            val freq = if (env > 0.5f) 0.16 else 0.21
                            sin(burstSamplesLeft * freq).toFloat() * 0.22f * env
                        }
                        13 -> {
                            // Heavy door bang / barricade thud
                            val env = (burstSamplesLeft / (sampleRate * 0.32f)).coerceIn(0f, 1f)
                            (sin(burstSamplesLeft * 0.025).toFloat() * 0.48f + filteredNoise * 0.36f) * env * env
                        }
                        else -> 0f
                    }
                    burstSamplesLeft--
                }
                if (isSprayingExtinguisher) {
                    burstSample += (white * 0.26f + filteredNoise * 0.24f)
                }

                // 6. Positional Howler vocalizations (PATROL howl, INVESTIGATE echo, CHASE screech, BLINDED shriek)
                var howlL = 0.0
                var howlR = 0.0
                if (howlerVoiceSamplesLeft > 0) {
                    val total = howlerVoiceTotalSamples.coerceAtLeast(1).toFloat()
                    val progress = 1f - (howlerVoiceSamplesLeft / total)
                    val env = when {
                        progress < 0.14f -> progress / 0.14f
                        progress > 0.72f -> ((1f - progress) / 0.28f).coerceAtLeast(0f)
                        else -> 1f
                    }
                    val vType = howlerVoiceType
                    val rawVoice: Double = when (vType) {
                        1 -> {
                            // Distant distorted howl revealing direction in PATROL
                            val f = 195.0 + 135.0 * sin(progress * PI) + 16.0 * sin(progress * 26.0)
                            howlPhase1 += 2.0 * PI * f / sampleRate
                            howlPhase2 += 2.0 * PI * (f * 1.49) / sampleRate
                            val tone = sin(howlPhase1) * 0.55 + sin(howlPhase2) * 0.32
                            val distorted = (tone * 1.8).coerceIn(-0.85, 0.85)
                            (distorted * 0.58 + bandNoise * 0.28) * env
                        }
                        2 -> {
                            // Short ghostly distorted echo/mimicry near misdirection marks
                            val pulse = 0.5 + 0.5 * sin(progress * PI * 4.0)
                            val f = 310.0 - 95.0 * progress + 28.0 * sin(progress * 19.0)
                            howlPhase1 += 2.0 * PI * f / sampleRate
                            (sin(howlPhase1) * 0.42 + bandNoise * 0.36) * env * pulse
                        }
                        3 -> {
                            // Intense metallic CHASE screech
                            val f = 420.0 + 210.0 * sin(progress * PI * 1.6)
                            howlPhase1 += 2.0 * PI * f / sampleRate
                            howlPhase2 += 2.0 * PI * (f * 1.37) / sampleRate
                            val harsh = ((sin(howlPhase1) + sin(howlPhase2)) * 1.7).coerceIn(-0.95, 0.95)
                            (harsh * 0.55 + white * 0.30) * env
                        }
                        4 -> {
                            // Choked downward BLINDED warble
                            val f = 490.0 - 310.0 * progress + 38.0 * sin(progress * 34.0)
                            howlPhase1 += 2.0 * PI * f.coerceAtLeast(90.0) / sampleRate
                            (sin(howlPhase1) * 0.50 + filteredNoise * 0.32) * env
                        }
                        else -> 0.0
                    }
                    if (howlPhase1 > 2.0 * PI) howlPhase1 -= 2.0 * PI
                    if (howlPhase2 > 2.0 * PI) howlPhase2 -= 2.0 * PI

                    val hp = howlerVoicePan
                    val hg = howlerVoiceGain * 0.65
                    howlL = rawVoice * hg * ((1f - hp) * 0.5f).coerceIn(0.12f, 1f)
                    howlR = rawVoice * hg * ((1f + hp) * 0.5f).coerceIn(0.12f, 1f)
                    howlerVoiceSamplesLeft--
                }

                // 7. Local Sanity Hallucination stereo audio cues
                var hallL = 0.0
                var hallR = 0.0
                if (hallVoiceSamplesLeft > 0) {
                    val total = hallVoiceTotalSamples.coerceAtLeast(1).toFloat()
                    val progress = 1f - (hallVoiceSamplesLeft / total)
                    val hType = hallVoiceType
                    val rawHall: Double = when (hType) {
                        1 -> {
                            // 4 brief muffled false footsteps behind a nearby wall
                            val beat = (progress * 4.0f) % 1.0f
                            val stepClick = if (beat < 0.22f) (1f - beat / 0.22f) else 0f
                            val fade = (1f - progress * 0.35f)
                            (filteredNoise * 0.72 + sin(progress * 80.0) * 0.18) * stepClick * stepClick * fade
                        }
                        2 -> {
                            // Distant breathy sibilant whisper
                            val env = sin(progress * PI).toFloat()
                            val syll = 0.45 + 0.55 * sin(progress * PI * 7.0)
                            hallPhase += 2.0 * PI * (620.0 + 180.0 * sin(progress * 11.0)) / sampleRate
                            (bandNoise * 0.62 + sin(hallPhase) * 0.14) * env * syll
                        }
                        3 -> {
                            // Distorted eerie echo near misdirection_trail / fake EXIT
                            val env = (1f - progress) * (0.55f + 0.45f * sin(progress * PI * 5.0).toFloat())
                            hallPhase += 2.0 * PI * (270.0 - 70.0 * progress) / sampleRate
                            (sin(hallPhase) * 0.42 + bandNoise * 0.32) * env.coerceAtLeast(0f)
                        }
                        else -> 0.0
                    }
                    if (hallPhase > 2.0 * PI) hallPhase -= 2.0 * PI

                    val hp = hallVoicePan
                    val hg = hallVoiceGain * 0.72
                    hallL = rawHall * hg * ((1f - hp) * 0.5f).coerceIn(0.08f, 1f)
                    hallR = rawHall * hg * ((1f + hp) * 0.5f).coerceIn(0.08f, 1f)
                    hallVoiceSamplesLeft--
                }

                val duckCoeff = if (duckTarget < smoothedDuck) 0.0028f else 0.0007f
                smoothedDuck += (duckTarget - smoothedDuck) * duckCoeff
                val vol = (baseVol * smoothedDuck).coerceIn(0f, 1f)

                val center = ambientSample + stepSample + burstSample
                val leftMix = ((center + droneMono * eGainL + howlL + hallL) * vol).coerceIn(-0.95, 0.95)
                val rightMix = ((center + droneMono * eGainR + howlR + hallR) * vol).coerceIn(-0.95, 0.95)
                buffer[i * 2] = (leftMix * 32767.0).toInt().toShort()
                buffer[i * 2 + 1] = (rightMix * 32767.0).toInt().toShort()
            }

            try {
                track.write(buffer, 0, chunkFrames * 2)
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
