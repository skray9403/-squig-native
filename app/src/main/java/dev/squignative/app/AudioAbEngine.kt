package dev.squignative.app

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaPlayer
import android.media.audiofx.DynamicsProcessing
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Native Android A/B Audio Testing Engine:
 * - Local Music playback (MediaPlayer + glitch-free fixed-cutoff DynamicsProcessing EQ, scrub/seek)
 * - Auto Volume Normalization (handled inside DynamicsProcessing input gain so A <-> B never drops audio)
 * - Manual Volume control (0..100%)
 * - Real-time Pink Noise (PK/LSC/HSC biquads) & 20 Hz - 20 kHz Sine Tone generators
 */
class AudioAbEngine(private val context: Context) {
    private val dpLock = Any()
    private var mediaPlayer: MediaPlayer? = null
    private var dynamicsProcessing: DynamicsProcessing? = null
    private var synthJob: Job? = null
    private var audioTrack: AudioTrack? = null

    @Volatile
    private var eqEnabled: Boolean = false

    @Volatile
    private var loudnessNormalize: Boolean = true

    @Volatile
    private var masterVolume: Float = 0.85f

    @Volatile
    private var activePeq: PeqResult? = null

    @Volatile
    private var toneFreqHz: Double = 1000.0

    companion object {
        // Strictly ascending band cutoff frequencies locked at DynamicsProcessing creation time
        // so live A <-> B updates never alter filter cutoffs and never stall Android's audio HAL.
        private val BAND_CUTOFFS = floatArrayOf(
            45f, 90f, 180f, 360f, 720f, 1440f, 2880f, 5760f, 11520f, 20000f
        )
        private val BAND_CENTERS = doubleArrayOf(
            31.5, 63.0, 125.0, 250.0, 500.0, 1000.0, 2000.0, 4000.0, 8000.0, 14000.0
        )
    }

    fun setPeq(result: PeqResult?) {
        activePeq = result
        applyDynamicsEq()
    }

    fun setEqEnabled(enabled: Boolean) {
        eqEnabled = enabled
        applyDynamicsEq()
    }

    fun setLoudnessNormalize(enabled: Boolean) {
        loudnessNormalize = enabled
        applyDynamicsEq()
    }

    fun setMasterVolume(volume: Float) {
        masterVolume = volume.coerceIn(0f, 1f)
        applyMediaPlayerVolume()
    }

    fun setToneFrequency(freqHz: Double) {
        toneFreqHz = freqHz.coerceIn(20.0, 20000.0)
    }

    fun currentPositionMs(): Int = runCatching { mediaPlayer?.currentPosition ?: 0 }.getOrDefault(0)
    fun durationMs(): Int = runCatching { mediaPlayer?.duration ?: 0 }.getOrDefault(0)
    fun isMusicPlaying(): Boolean = runCatching { mediaPlayer?.isPlaying == true }.getOrDefault(false)

    fun seekTo(positionMs: Int) {
        runCatching {
            val mp = mediaPlayer ?: return
            val dur = mp.duration.coerceAtLeast(0)
            mp.seekTo(positionMs.coerceIn(0, dur))
        }
    }

    fun loadMusic(uri: Uri, onPrepared: () -> Unit, onError: (String) -> Unit) {
        stopSynth()
        releaseMediaPlayer()
        try {
            val mp = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                setDataSource(context, uri)
                isLooping = true
                setOnPreparedListener {
                    attachDynamicsProcessing(it.audioSessionId)
                    applyDynamicsEq()
                    applyMediaPlayerVolume()
                    onPrepared()
                }
                setOnErrorListener { _, what, extra ->
                    onError("Audio playback error ($what/$extra)")
                    true
                }
                prepareAsync()
            }
            mediaPlayer = mp
        } catch (e: Exception) {
            onError(e.message ?: "Could not load selected audio track.")
        }
    }

    fun toggleMusicPlay(): Boolean {
        val mp = mediaPlayer ?: return false
        stopSynth()
        return if (mp.isPlaying) {
            mp.pause()
            false
        } else {
            if (dynamicsProcessing == null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                attachDynamicsProcessing(mp.audioSessionId)
            }
            applyDynamicsEq()
            applyMediaPlayerVolume()
            mp.start()
            true
        }
    }

    fun stopMusic() {
        mediaPlayer?.let { if (it.isPlaying) it.pause() }
    }

    private fun applyMediaPlayerVolume() {
        val mp = mediaPlayer ?: return
        val hasDp = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && dynamicsProcessing != null
        val peq = activePeq
        // If DynamicsProcessing is attached, A/B loudness normalization is handled smoothly inside
        // dp.setInputGainAllChannelsTo so MediaPlayer volume stays completely steady on A <-> B toggles.
        val aCompLin = if (!hasDp && loudnessNormalize && !eqEnabled && peq != null && peq.preampDb < 0.0) {
            10.0.pow(peq.preampDb / 20.0).toFloat()
        } else 1f
        val gain = (masterVolume * aCompLin).coerceIn(0f, 1f)
        runCatching { mp.setVolume(gain, gain) }
    }

    fun startPinkNoise(scope: CoroutineScope) {
        stopMusic()
        stopSynth()
        synthJob = scope.launch(Dispatchers.Default) {
            val sampleRate = 48000
            val minBuf = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(4096)

            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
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
            audioTrack = track
            track.play()

            val buffer = ShortArray(1024)
            val rng = Random(System.nanoTime())
            var b0 = 0.0; var b1 = 0.0; var b2 = 0.0
            var b3 = 0.0; var b4 = 0.0; var b5 = 0.0; var b6 = 0.0
            var cachedFilters: List<BiquadState> = emptyList()
            var cachedPeqRef: PeqResult? = null
            var cachedPreampLin = 1.0
            var lastUseEq = false

            try {
                while (isActive) {
                    val peq = activePeq
                    if (peq !== cachedPeqRef) {
                        cachedPeqRef = peq
                        cachedFilters = peq?.filters?.map {
                            BiquadState.fromFilter(it, sampleRate.toDouble())
                        }.orEmpty()
                        cachedPreampLin = if (peq != null) 10.0.pow(peq.preampDb / 20.0) else 1.0
                    }
                    val useEq = eqEnabled && cachedFilters.isNotEmpty()
                    if (useEq && !lastUseEq) {
                        cachedFilters.forEach { it.reset() }
                    }
                    lastUseEq = useEq
                    val vol = masterVolume.toDouble()
                    val normLin = if (loudnessNormalize) cachedPreampLin else if (useEq) cachedPreampLin else 1.0
                    for (i in buffer.indices) {
                        val white = rng.nextDouble() * 2.0 - 1.0
                        b0 = 0.99886 * b0 + white * 0.0555179
                        b1 = 0.99332 * b1 + white * 0.0750759
                        b2 = 0.96900 * b2 + white * 0.1538520
                        b3 = 0.86650 * b3 + white * 0.3104856
                        b4 = 0.55000 * b4 + white * 0.5329522
                        b5 = -0.7616 * b5 - white * 0.0168980
                        var sample = (b0 + b1 + b2 + b3 + b4 + b5 + b6 + white * 0.5362) * 0.055 * vol * normLin
                        b6 = white * 0.115926
                        if (useEq) {
                            for (flt in cachedFilters) {
                                sample = flt.process(sample)
                            }
                        }
                        if (!sample.isFinite()) sample = 0.0
                        buffer[i] = (sample.coerceIn(-0.98, 0.98) * Short.MAX_VALUE).toInt().toShort()
                    }
                    track.write(buffer, 0, buffer.size)
                }
            } finally {
                runCatching { track.stop() }
                runCatching { track.release() }
                if (audioTrack === track) audioTrack = null
            }
        }
    }

    fun startTone(scope: CoroutineScope) {
        stopMusic()
        stopSynth()
        synthJob = scope.launch(Dispatchers.Default) {
            val sampleRate = 48000
            val minBuf = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(4096)

            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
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
            audioTrack = track
            track.play()

            val buffer = ShortArray(1024)
            var phase = 0.0
            try {
                while (isActive) {
                    val f = toneFreqHz
                    val peq = activePeq
                    val preampLin = if (peq != null) 10.0.pow(peq.preampDb / 20.0) else 1.0
                    val eqGainLin = if (eqEnabled && peq != null) {
                        10.0.pow((peq.preampDb + EqGenerator.combinedResponseDb(f, peq.filters)) / 20.0)
                    } else if (loudnessNormalize) {
                        preampLin
                    } else 1.0
                    val amp = 0.22 * masterVolume.toDouble() * eqGainLin
                    val step = 2.0 * PI * f / sampleRate
                    for (i in buffer.indices) {
                        val s = sin(phase) * amp
                        phase += step
                        if (phase > 2.0 * PI) phase -= 2.0 * PI
                        buffer[i] = (s.coerceIn(-0.95, 0.95) * Short.MAX_VALUE).toInt().toShort()
                    }
                    track.write(buffer, 0, buffer.size)
                }
            } finally {
                runCatching { track.stop() }
                runCatching { track.release() }
                if (audioTrack === track) audioTrack = null
            }
        }
    }

    fun stopSynth() {
        synthJob?.cancel()
        synthJob = null
    }

    private fun attachDynamicsProcessing(audioSessionId: Int) {
        synchronized(dpLock) {
            releaseDynamicsLocked()
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
            runCatching {
                val initPreEq = DynamicsProcessing.Eq(true, true, BAND_CUTOFFS.size).apply {
                    for (i in BAND_CUTOFFS.indices) {
                        setBand(i, DynamicsProcessing.EqBand(true, BAND_CUTOFFS[i], 0f))
                    }
                }
                val config = DynamicsProcessing.Config.Builder(
                    DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
                    2,
                    true, BAND_CUTOFFS.size,
                    false, 0,
                    false, 0,
                    false
                )
                    .setPreEqAllChannelsTo(initPreEq)
                    .build()
                dynamicsProcessing = DynamicsProcessing(0, audioSessionId, config).apply {
                    enabled = true
                }
            }
        }
    }

    private fun applyDynamicsEq() {
        applyMediaPlayerVolume()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
        synchronized(dpLock) {
            var dp = dynamicsProcessing
            val mp = mediaPlayer
            if (dp == null && mp != null) {
                attachDynamicsProcessing(mp.audioSessionId)
                dp = dynamicsProcessing
            }
            if (dp == null) return
            val peq = activePeq
            val applyResult = runCatching {
                // Keep cutoff frequencies identical and update gains band-by-band so
                // Android's DynamicsProcessing HAL never resets or drops audio on A <-> B switches.
                for (i in BAND_CUTOFFS.indices) {
                    val gain = if (eqEnabled && peq != null) {
                        EqGenerator.combinedResponseDb(BAND_CENTERS[i], peq.filters)
                            .toFloat()
                            .coerceIn(-12f, 12f)
                    } else 0f
                    dp.setPreEqBandAllChannelsTo(i, DynamicsProcessing.EqBand(true, BAND_CUTOFFS[i], gain))
                }
                val inputGain = when {
                    eqEnabled && peq != null -> peq.preampDb.toFloat()
                    loudnessNormalize && peq != null -> peq.preampDb.toFloat()
                    else -> 0f
                }
                dp.setInputGainAllChannelsTo(inputGain)
                if (!dp.enabled) dp.enabled = true
            }
            if (applyResult.isFailure && mp != null) {
                // Transparently recover if audio HAL dropped effect control
                attachDynamicsProcessing(mp.audioSessionId)
                dynamicsProcessing?.let { recovered ->
                    runCatching {
                        for (i in BAND_CUTOFFS.indices) {
                            val gain = if (eqEnabled && peq != null) {
                                EqGenerator.combinedResponseDb(BAND_CENTERS[i], peq.filters)
                                    .toFloat()
                                    .coerceIn(-12f, 12f)
                            } else 0f
                            recovered.setPreEqBandAllChannelsTo(i, DynamicsProcessing.EqBand(true, BAND_CUTOFFS[i], gain))
                        }
                        val inputGain = when {
                            eqEnabled && peq != null -> peq.preampDb.toFloat()
                            loudnessNormalize && peq != null -> peq.preampDb.toFloat()
                            else -> 0f
                        }
                        recovered.setInputGainAllChannelsTo(inputGain)
                        recovered.enabled = true
                    }
                }
            }
        }
    }

    private fun releaseDynamicsLocked() {
        runCatching { dynamicsProcessing?.release() }
        dynamicsProcessing = null
    }

    private fun releaseDynamics() {
        synchronized(dpLock) { releaseDynamicsLocked() }
    }

    private fun releaseMediaPlayer() {
        releaseDynamics()
        runCatching { mediaPlayer?.stop() }
        runCatching { mediaPlayer?.release() }
        mediaPlayer = null
    }

    fun release() {
        stopSynth()
        releaseMediaPlayer()
    }

    private class BiquadState(
        private val b0: Double,
        private val b1: Double,
        private val b2: Double,
        private val a1: Double,
        private val a2: Double
    ) {
        private var x1 = 0.0; private var x2 = 0.0
        private var y1 = 0.0; private var y2 = 0.0

        fun reset() {
            x1 = 0.0; x2 = 0.0; y1 = 0.0; y2 = 0.0
        }

        fun process(x: Double): Double {
            val y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
            if (!y.isFinite()) {
                reset()
                return 0.0
            }
            x2 = x1; x1 = x
            y2 = y1; y1 = y
            return y
        }

        companion object {
            fun fromFilter(filter: PeqFilter, fs: Double): BiquadState = when (filter.type) {
                FilterType.PK -> peaking(filter.frequencyHz, filter.gainDb, filter.q, fs)
                FilterType.LSC -> lowShelf(filter.frequencyHz, filter.gainDb, filter.q, fs)
                FilterType.HSC -> highShelf(filter.frequencyHz, filter.gainDb, filter.q, fs)
            }

            fun peaking(fc: Double, gainDb: Double, q: Double, fs: Double): BiquadState {
                if (abs(gainDb) < 1e-4) return BiquadState(1.0, 0.0, 0.0, 0.0, 0.0)
                val a = 10.0.pow(gainDb / 40.0)
                val w0 = 2.0 * PI * fc / fs
                val alpha = sin(w0) / (2.0 * q)
                val cosW0 = cos(w0)
                val a0 = 1.0 + alpha / a
                return BiquadState(
                    b0 = (1.0 + alpha * a) / a0,
                    b1 = (-2.0 * cosW0) / a0,
                    b2 = (1.0 - alpha * a) / a0,
                    a1 = (-2.0 * cosW0) / a0,
                    a2 = (1.0 - alpha / a) / a0
                )
            }

            fun lowShelf(fc: Double, gainDb: Double, q: Double, fs: Double): BiquadState {
                if (abs(gainDb) < 1e-4) return BiquadState(1.0, 0.0, 0.0, 0.0, 0.0)
                val a = 10.0.pow(gainDb / 40.0)
                val w0 = 2.0 * PI * fc / fs
                val cosW0 = cos(w0)
                val alpha = sin(w0) / (2.0 * q)
                val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha
                val a0 = (a + 1.0) + (a - 1.0) * cosW0 + twoSqrtAAlpha
                return BiquadState(
                    b0 = (a * ((a + 1.0) - (a - 1.0) * cosW0 + twoSqrtAAlpha)) / a0,
                    b1 = (2.0 * a * ((a - 1.0) - (a + 1.0) * cosW0)) / a0,
                    b2 = (a * ((a + 1.0) - (a - 1.0) * cosW0 - twoSqrtAAlpha)) / a0,
                    a1 = (-2.0 * ((a - 1.0) + (a + 1.0) * cosW0)) / a0,
                    a2 = ((a + 1.0) + (a - 1.0) * cosW0 - twoSqrtAAlpha) / a0
                )
            }

            fun highShelf(fc: Double, gainDb: Double, q: Double, fs: Double): BiquadState {
                if (abs(gainDb) < 1e-4) return BiquadState(1.0, 0.0, 0.0, 0.0, 0.0)
                val a = 10.0.pow(gainDb / 40.0)
                val w0 = 2.0 * PI * fc / fs
                val cosW0 = cos(w0)
                val alpha = sin(w0) / (2.0 * q)
                val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha
                val a0 = (a + 1.0) - (a - 1.0) * cosW0 + twoSqrtAAlpha
                return BiquadState(
                    b0 = (a * ((a + 1.0) + (a - 1.0) * cosW0 + twoSqrtAAlpha)) / a0,
                    b1 = (-2.0 * a * ((a - 1.0) + (a + 1.0) * cosW0)) / a0,
                    b2 = (a * ((a + 1.0) + (a - 1.0) * cosW0 - twoSqrtAAlpha)) / a0,
                    a1 = (2.0 * ((a - 1.0) - (a + 1.0) * cosW0)) / a0,
                    a2 = ((a + 1.0) - (a - 1.0) * cosW0 - twoSqrtAAlpha) / a0
                )
            }
        }
    }
}
