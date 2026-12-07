package dev.squignative.app

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Bit-Exact Native A/B Audio Testing Engine:
 * - Local Music playback via MediaExtractor + MediaCodec -> AudioTrack through exact cascaded
 *   64-bit biquad filters (PK, LSC, HSC), with explicit multichannel-to-stereo downmixing.
 * - Generation-token ownership prevents cancelled coroutines from clobbering newer A/B sessions.
 * - Symmetric RMS level matching attenuates whichever side (A or B) is louder to min(rawRms, eqRms).
 */
class AudioAbEngine(private val context: Context) {
    private val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val playbackToken = AtomicLong(0L)
    private var musicJob: Job? = null
    private var synthJob: Job? = null
    private var audioTrack: AudioTrack? = null

    @Volatile
    private var loadedUri: Uri? = null

    @Volatile
    private var musicPlaying: Boolean = false

    @Volatile
    private var musicDurationMs: Int = 0

    @Volatile
    private var musicPositionMs: Int = 0

    @Volatile
    private var pendingSeekMs: Int = -1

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
        @Volatile
        var activeAbSessionId: Int = -1

        /**
         * Symmetric RMS level matching: attenuates whichever path (A raw or B EQ) is louder
         * down to min(rawRms, eqRms), never amplifying either path above 1.0.
         */
        internal fun computeSymmetricRmsGains(rawRmsSq: Double, eqRmsSq: Double): Pair<Double, Double> {
            val rawRms = sqrt(rawRmsSq.coerceAtLeast(1e-10))
            val eqRms = sqrt(eqRmsSq.coerceAtLeast(1e-10))
            val targetRms = min(rawRms, eqRms)
            val aGain = (targetRms / rawRms).coerceIn(0.05, 1.0)
            val bGain = (targetRms / eqRms).coerceIn(0.05, 1.0)
            return aGain to bGain
        }

        /**
         * Downmixes an interleaved multichannel PCM frame (1, 2, 4, 6/5.1, or 8/7.1 channels)
         * into normalized stereo (L, R) in [-1.0, 1.0].
         */
        internal fun isSupportedChannelCount(channels: Int): Boolean =
            channels == 1 || channels == 2 || channels == 6 || channels == 8

        /**
         * ITU-R BS.775 stereo downmix with unity front-channel gain (1.0) and -3 dB (0.7071)
         * center/surround coefficients, using peak-dependent protection instead of unconditional
         * global attenuation. Rejects unsupported ambiguous channel counts.
         */
        internal fun downmixFrameToStereo(samples: ShortArray, offset: Int, rawChannels: Int): Pair<Double, Double> {
            require(isSupportedChannelCount(rawChannels)) {
                "Unsupported channel count: $rawChannels (only Mono, Stereo, 5.1, and 7.1 are supported)."
            }
            val inv = 1.0 / 32768.0
            val rawPair = when (rawChannels) {
                1 -> {
                    val m = samples[offset] * inv
                    m to m
                }
                2 -> (samples[offset] * inv) to (samples[offset + 1] * inv)
                6 -> {
                    // ITU-R BS.775 5.1: FL, FR, FC, LFE, SL, SR
                    val fl = samples[offset] * inv
                    val fr = samples[offset + 1] * inv
                    val fc = samples[offset + 2] * inv
                    val sl = samples[offset + 4] * inv
                    val sr = samples[offset + 5] * inv
                    (fl + 0.70710678 * fc + 0.70710678 * sl) to (fr + 0.70710678 * fc + 0.70710678 * sr)
                }
                8 -> {
                    // 7.1: FL, FR, FC, LFE, BL, BR, SL, SR
                    val fl = samples[offset] * inv
                    val fr = samples[offset + 1] * inv
                    val fc = samples[offset + 2] * inv
                    val bl = samples[offset + 4] * inv
                    val br = samples[offset + 5] * inv
                    val sl = samples[offset + 6] * inv
                    val sr = samples[offset + 7] * inv
                    (fl + 0.70710678 * fc + 0.70710678 * bl + 0.70710678 * sl) to
                        (fr + 0.70710678 * fc + 0.70710678 * br + 0.70710678 * sr)
                }
                else -> error("Unsupported channel count: $rawChannels")
            }
            val peak = maxOf(abs(rawPair.first), abs(rawPair.second))
            return if (peak > 0.99) {
                val scale = 0.99 / peak
                (rawPair.first * scale) to (rawPair.second * scale)
            } else {
                rawPair
            }
        }
    }

    fun setPeq(result: PeqResult?) {
        activePeq = result
    }

    fun setEqEnabled(enabled: Boolean) {
        eqEnabled = enabled
    }

    fun setLoudnessNormalize(enabled: Boolean) {
        loudnessNormalize = enabled
    }

    fun setMasterVolume(volume: Float) {
        masterVolume = volume.coerceIn(0f, 1f)
    }

    fun setToneFrequency(freqHz: Double) {
        toneFreqHz = freqHz.coerceIn(20.0, 20000.0)
    }

    fun currentPositionMs(): Int = musicPositionMs
    fun durationMs(): Int = musicDurationMs
    fun isMusicPlaying(): Boolean = musicPlaying

    fun seekTo(positionMs: Int) {
        val target = positionMs.coerceIn(0, musicDurationMs.coerceAtLeast(0))
        musicPositionMs = target
        pendingSeekMs = target
    }

    fun loadMusic(uri: Uri, onPrepared: () -> Unit, onError: (String) -> Unit) {
        stopAllPlayback()
        loadedUri = uri
        musicPositionMs = 0
        pendingSeekMs = -1

        engineScope.launch(Dispatchers.IO) {
            val probe = runCatching {
                val ex = MediaExtractor()
                try {
                    ex.setDataSource(context, uri, null)
                    var durMs = 0
                    var foundAudio = false
                    for (i in 0 until ex.trackCount) {
                        val fmt = ex.getTrackFormat(i)
                        val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                        if (mime.startsWith("audio/")) {
                            val ch = if (fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else 2
                            if (!isSupportedChannelCount(ch)) {
                                error("Unsupported audio layout ($ch channels). Only Mono, Stereo, 5.1, and 7.1 are supported.")
                            }
                            foundAudio = true
                            if (fmt.containsKey(MediaFormat.KEY_DURATION)) {
                                durMs = (fmt.getLong(MediaFormat.KEY_DURATION) / 1000L).toInt().coerceAtLeast(0)
                            }
                            break
                        }
                    }
                    if (!foundAudio) error("Selected file has no audio track.")
                    durMs
                } finally {
                    ex.release()
                }
            }
            probe.onSuccess { dur ->
                musicDurationMs = dur
                launch(Dispatchers.Main) { onPrepared() }
            }.onFailure { err ->
                loadedUri = null
                launch(Dispatchers.Main) { onError(err.message ?: "Could not load selected audio track.") }
            }
        }
    }

    fun toggleMusicPlay(): Boolean {
        val uri = loadedUri ?: return false
        return if (musicPlaying) {
            stopAllPlayback()
            false
        } else {
            val token = playbackToken.incrementAndGet()
            synthJob?.cancel(); synthJob = null
            musicJob?.cancel(); musicJob = null
            musicPlaying = true
            SystemEqService.setAbBypass(context, true)
            startMusicDecodeLoop(uri, token)
            true
        }
    }

    fun stopMusic() {
        if (musicPlaying) stopAllPlayback()
    }

    fun stopSynth() {
        if (synthJob != null) stopAllPlayback()
    }

    private fun stopAllPlayback() {
        playbackToken.incrementAndGet()
        musicPlaying = false
        musicJob?.cancel(); musicJob = null
        synthJob?.cancel(); synthJob = null
        activeAbSessionId = -1
        SystemEqService.setAbBypass(context, false)
    }

    private fun startMusicDecodeLoop(uri: Uri, myToken: Long) {
        musicJob = engineScope.launch(Dispatchers.Default) {
            var extractor: MediaExtractor? = null
            var codec: MediaCodec? = null
            var track: AudioTrack? = null

            try {
                extractor = MediaExtractor().apply { setDataSource(context, uri, null) }
                var audioTrackIndex = -1
                var format: MediaFormat? = null
                for (i in 0 until extractor.trackCount) {
                    val f = extractor.getTrackFormat(i)
                    if (f.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                        audioTrackIndex = i
                        format = f
                        break
                    }
                }
                if (audioTrackIndex < 0 || format == null) return@launch
                extractor.selectTrack(audioTrackIndex)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: return@launch
                var sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                var rawChannelCount = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                if (format.containsKey(MediaFormat.KEY_DURATION)) {
                    musicDurationMs = (format.getLong(MediaFormat.KEY_DURATION) / 1000L).toInt().coerceAtLeast(0)
                }

                if (musicPositionMs > 0) {
                    extractor.seekTo(musicPositionMs * 1000L, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                }

                codec = MediaCodec.createDecoderByType(mime)
                codec.configure(format, null, null, 0)
                codec.start()

                fun createStereoTrack(sr: Int): AudioTrack {
                    val minBuf = AudioTrack.getMinBufferSize(
                        sr,
                        AudioFormat.CHANNEL_OUT_STEREO,
                        AudioFormat.ENCODING_PCM_16BIT
                    ).coerceAtLeast(8192)
                    return AudioTrack.Builder()
                        .setAudioAttributes(
                            AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_MEDIA)
                                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                                .build()
                        )
                        .setAudioFormat(
                            AudioFormat.Builder()
                                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                .setSampleRate(sr)
                                .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                                .build()
                        )
                        .setBufferSizeInBytes(minBuf)
                        .setTransferMode(AudioTrack.MODE_STREAM)
                        .build().apply {
                            if (playbackToken.get() == myToken) {
                                activeAbSessionId = audioSessionId
                            }
                            play()
                        }
                }

                track = createStereoTrack(sampleRate)
                audioTrack = track

                val bufferInfo = MediaCodec.BufferInfo()
                var cachedPeqRef: PeqResult? = null
                var leftFilters: List<BiquadState> = emptyList()
                var rightFilters: List<BiquadState> = emptyList()
                var cachedPreampLin = 1.0
                var lastUseEq = false
                var rawRmsSq = 1e-4
                var eqRmsSq = 1e-4
                var inShorts = ShortArray(4096)
                var stereoOut = ShortArray(4096)
                var inputEos = false

                while (isActive && musicPlaying && playbackToken.get() == myToken) {
                    val seekTarget = pendingSeekMs
                    if (seekTarget >= 0) {
                        pendingSeekMs = -1
                        extractor.seekTo(seekTarget * 1000L, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                        codec.flush()
                        leftFilters.forEach { it.reset() }
                        rightFilters.forEach { it.reset() }
                        inputEos = false
                    }

                    if (!inputEos) {
                        val inIdx = codec.dequeueInputBuffer(5_000)
                        if (inIdx >= 0) {
                            val inBuf = codec.getInputBuffer(inIdx)
                            if (inBuf != null) {
                                val read = extractor.readSampleData(inBuf, 0)
                                if (read < 0) {
                                    extractor.seekTo(0L, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                                    val retry = extractor.readSampleData(inBuf, 0)
                                    if (retry < 0) {
                                        codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                        inputEos = true
                                    } else {
                                        codec.queueInputBuffer(inIdx, 0, retry, extractor.sampleTime, 0)
                                        extractor.advance()
                                    }
                                } else {
                                    codec.queueInputBuffer(inIdx, 0, read, extractor.sampleTime, 0)
                                    extractor.advance()
                                }
                            }
                        }
                    }

                    val outIdx = codec.dequeueOutputBuffer(bufferInfo, 10_000)
                    when {
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val newFmt = codec.outputFormat
                            val newSr = newFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            rawChannelCount = newFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                            if (newSr != sampleRate) {
                                sampleRate = newSr
                                cachedPeqRef = null
                                runCatching { track?.stop(); track?.release() }
                                track = createStereoTrack(sampleRate)
                                audioTrack = track
                            }
                        }
                        outIdx >= 0 -> {
                            val outBuf = codec.getOutputBuffer(outIdx)
                            if (outBuf != null && bufferInfo.size > 0) {
                                musicPositionMs = (bufferInfo.presentationTimeUs / 1000L).toInt().coerceAtLeast(0)
                                outBuf.position(bufferInfo.offset)
                                outBuf.limit(bufferInfo.offset + bufferInfo.size)
                                val shortBuf = outBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                                val sampleCount = shortBuf.remaining()
                                if (inShorts.size < sampleCount) inShorts = ShortArray(sampleCount)
                                shortBuf.get(inShorts, 0, sampleCount)

                                val frames = sampleCount / rawChannelCount
                                val neededStereo = frames * 2
                                if (stereoOut.size < neededStereo) stereoOut = ShortArray(neededStereo)

                                val peq = activePeq
                                if (peq !== cachedPeqRef) {
                                    cachedPeqRef = peq
                                    leftFilters = peq?.filters?.map { BiquadState.fromFilter(it, sampleRate.toDouble()) }.orEmpty()
                                    rightFilters = peq?.filters?.map { BiquadState.fromFilter(it, sampleRate.toDouble()) }.orEmpty()
                                    cachedPreampLin = if (peq != null) 10.0.pow(peq.preampDb / 20.0) else 1.0
                                }

                                val useEq = eqEnabled && leftFilters.isNotEmpty()
                                if (useEq && !lastUseEq) {
                                    leftFilters.forEach { it.reset() }
                                    rightFilters.forEach { it.reset() }
                                }
                                lastUseEq = useEq

                                val vol = masterVolume.toDouble()
                                val (aGain, bGain) = if (loudnessNormalize && peq != null) {
                                    computeSymmetricRmsGains(rawRmsSq, eqRmsSq)
                                } else (1.0 to 1.0)

                                var blockRawSq = 0.0
                                var blockEqSq = 0.0

                                for (f in 0 until frames) {
                                    val (rawL, rawR) = downmixFrameToStereo(inShorts, f * rawChannelCount, rawChannelCount)
                                    var eqL = rawL * cachedPreampLin
                                    var eqR = rawR * cachedPreampLin
                                    for (flt in leftFilters) eqL = flt.process(eqL)
                                    for (flt in rightFilters) eqR = flt.process(eqR)

                                    blockRawSq += rawL * rawL + rawR * rawR
                                    blockEqSq += eqL * eqL + eqR * eqR

                                    val outL = if (useEq) eqL * bGain * vol else rawL * aGain * vol
                                    val outR = if (useEq) eqR * bGain * vol else rawR * aGain * vol
                                    stereoOut[f * 2] = (outL.coerceIn(-0.99, 0.99) * Short.MAX_VALUE).toInt().toShort()
                                    stereoOut[f * 2 + 1] = (outR.coerceIn(-0.99, 0.99) * Short.MAX_VALUE).toInt().toShort()
                                }
                                if (frames > 0) {
                                    rawRmsSq = 0.92 * rawRmsSq + 0.08 * (blockRawSq / (frames * 2))
                                    eqRmsSq = 0.92 * eqRmsSq + 0.08 * (blockEqSq / (frames * 2))
                                }
                                track?.write(stereoOut, 0, neededStereo)
                            }
                            codec.releaseOutputBuffer(outIdx, false)
                        }
                    }
                }
            } catch (_: Exception) {
                // Clean exit on cancel or decode error
            } finally {
                runCatching { track?.stop(); track?.release() }
                runCatching { codec?.stop(); codec?.release() }
                runCatching { extractor?.release() }
                // Only clear shared state if this coroutine still owns the active playback token
                if (playbackToken.get() == myToken) {
                    musicPlaying = false
                    activeAbSessionId = -1
                    if (audioTrack === track) audioTrack = null
                    SystemEqService.setAbBypass(context, false)
                }
            }
        }
    }

    fun startPinkNoise(scope: CoroutineScope) {
        val myToken = playbackToken.incrementAndGet()
        musicPlaying = false
        musicJob?.cancel(); musicJob = null
        synthJob?.cancel(); synthJob = null
        SystemEqService.setAbBypass(context, true)

        synthJob = scope.launch(Dispatchers.Default) {
            var track: AudioTrack? = null
            try {
                val sampleRate = 48000
                val minBuf = AudioTrack.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                ).coerceAtLeast(4096)

                track = AudioTrack.Builder()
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
                if (playbackToken.get() == myToken) {
                    audioTrack = track
                    activeAbSessionId = track.audioSessionId
                }
                track.play()

                val buffer = ShortArray(1024)
                val rng = Random(System.nanoTime())
                var b0 = 0.0; var b1 = 0.0; var b2 = 0.0
                var b3 = 0.0; var b4 = 0.0; var b5 = 0.0; var b6 = 0.0
                var cachedFilters: List<BiquadState> = emptyList()
                var cachedPeqRef: PeqResult? = null
                var cachedPreampLin = 1.0
                var lastUseEq = false
                var rawRmsSq = 1e-4
                var eqRmsSq = 1e-4
                while (isActive && playbackToken.get() == myToken) {
                    val peq = activePeq
                    if (peq !== cachedPeqRef) {
                        cachedPeqRef = peq
                        cachedFilters = peq?.filters?.map {
                            BiquadState.fromFilter(it, sampleRate.toDouble())
                        }.orEmpty()
                        cachedPreampLin = if (peq != null) 10.0.pow(peq.preampDb / 20.0) else 1.0
                    }
                    val useEq = eqEnabled && cachedFilters.isNotEmpty()
                    if (useEq && !lastUseEq) cachedFilters.forEach { it.reset() }
                    lastUseEq = useEq

                    val vol = masterVolume.toDouble()
                    val (aGain, bGain) = if (loudnessNormalize && peq != null) {
                        computeSymmetricRmsGains(rawRmsSq, eqRmsSq)
                    } else (1.0 to 1.0)

                    var blockRawSq = 0.0
                    var blockEqSq = 0.0
                    for (i in buffer.indices) {
                        val white = rng.nextDouble() * 2.0 - 1.0
                        b0 = 0.99886 * b0 + white * 0.0555179
                        b1 = 0.99332 * b1 + white * 0.0750759
                        b2 = 0.96900 * b2 + white * 0.1538520
                        b3 = 0.86650 * b3 + white * 0.3104856
                        b4 = 0.55000 * b4 + white * 0.5329522
                        b5 = -0.7616 * b5 - white * 0.0168980
                        val rawSample = (b0 + b1 + b2 + b3 + b4 + b5 + b6 + white * 0.5362) * 0.055
                        b6 = white * 0.115926
                        var eqSample = rawSample * cachedPreampLin
                        for (flt in cachedFilters) eqSample = flt.process(eqSample)
                        if (!eqSample.isFinite()) eqSample = 0.0

                        blockRawSq += rawSample * rawSample
                        blockEqSq += eqSample * eqSample
                        val out = if (useEq) eqSample * bGain * vol else rawSample * aGain * vol
                        buffer[i] = (out.coerceIn(-0.98, 0.98) * Short.MAX_VALUE).toInt().toShort()
                    }
                    rawRmsSq = 0.90 * rawRmsSq + 0.10 * (blockRawSq / buffer.size)
                    eqRmsSq = 0.90 * eqRmsSq + 0.10 * (blockEqSq / buffer.size)
                    track.write(buffer, 0, buffer.size)
                }
            } finally {
                runCatching { track?.stop(); track?.release() }
                if (playbackToken.get() == myToken) {
                    activeAbSessionId = -1
                    if (audioTrack === track) audioTrack = null
                    SystemEqService.setAbBypass(context, false)
                }
            }
        }
    }

    fun startTone(scope: CoroutineScope) {
        val myToken = playbackToken.incrementAndGet()
        musicPlaying = false
        musicJob?.cancel(); musicJob = null
        synthJob?.cancel(); synthJob = null
        SystemEqService.setAbBypass(context, true)

        synthJob = scope.launch(Dispatchers.Default) {
            var track: AudioTrack? = null
            try {
                val sampleRate = 48000
                val minBuf = AudioTrack.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                ).coerceAtLeast(4096)

                track = AudioTrack.Builder()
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
                if (playbackToken.get() == myToken) {
                    audioTrack = track
                    activeAbSessionId = track.audioSessionId
                }
                track.play()

                val buffer = ShortArray(1024)
                var phase = 0.0
                while (isActive && playbackToken.get() == myToken) {
                    val f = toneFreqHz
                    val peq = activePeq
                    val preampDb = peq?.preampDb ?: 0.0
                    val preampLin = 10.0.pow(preampDb / 20.0)
                    val eqGainLin = if (eqEnabled && peq != null) {
                        10.0.pow((preampDb + EqGenerator.combinedResponseDb(f, peq.filters)) / 20.0)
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
                runCatching { track?.stop(); track?.release() }
                if (playbackToken.get() == myToken) {
                    activeAbSessionId = -1
                    if (audioTrack === track) audioTrack = null
                    SystemEqService.setAbBypass(context, false)
                }
            }
        }
    }

    fun release() {
        stopAllPlayback()
        engineScope.cancel()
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
