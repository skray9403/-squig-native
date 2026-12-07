package dev.squignative.app

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.audiofx.AudioEffect
import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.PresetReverb
import android.media.audiofx.Virtualizer
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt

data class SystemEqStatus(
    val running: Boolean = false,
    val eqEnabled: Boolean = true,
    val limiterEnabled: Boolean = true,
    val autoSwitchEnabled: Boolean = true,
    val connectedOutput: ConnectedAudioOutput = ConnectedAudioOutput("speaker:builtin", "Phone speaker", "Speaker"),
    val activeMode: String = "Default",
    val volumePercent: Int = 50,
    val activeProfile: SavedEqProfile? = null,
    val attachedSessionCount: Int = 0,
    val hasDumpPermission: Boolean = false,
    val hasEffectControl: Boolean = true
)

/**
 * Full Wavelet + Poweramp-style System-Wide Equalizer Foreground Service:
 * - Strict profile resolution: clears activeProfile to null when no matching device/mode/volume profile exists.
 * - Uses API 33+ getAudioDevicesForAttributes for accurate routed media output detection.
 * - Reconciles & prunes stale dumpsys sessions so dead sessions never leave global fallback muted.
 * - Monitors DynamicsProcessing.hasControl() ownership and exposes it in SystemEqStatus.
 */
class SystemEqService : Service() {
    companion object {
        private const val CHANNEL_ID = "squig_system_eq"
        private const val NOTIF_ID = 4201
        private const val ACTION_VOLUME_CHANGED = "android.media.VOLUME_CHANGED_ACTION"

        const val ACTION_START = "dev.squignative.app.action.START_EQ"
        const val ACTION_STOP = "dev.squignative.app.action.STOP_EQ"
        const val ACTION_TOGGLE_BYPASS = "dev.squignative.app.action.TOGGLE_BYPASS"
        const val ACTION_REFRESH_PROFILE = "dev.squignative.app.action.REFRESH_PROFILE"
        const val ACTION_SET_MODE = "dev.squignative.app.action.SET_MODE"
        const val ACTION_SET_AB_BYPASS = "dev.squignative.app.action.SET_AB_BYPASS"
        const val EXTRA_MODE = "extra_mode"
        const val EXTRA_AB_BYPASS = "extra_ab_bypass"

        private val BAND_FREQUENCIES: FloatArray = FloatArray(31) { i ->
            (20.0 * exp(i.toDouble() / 30.0 * ln(18000.0 / 20.0))).toFloat()
        }

        private val SESSION_ID_REGEX = Regex("""session(?:Id)?\s*[=:]\s*(\d+)""", RegexOption.IGNORE_CASE)

        private val _status = MutableStateFlow(SystemEqStatus())
        val status: StateFlow<SystemEqStatus> = _status.asStateFlow()

        fun start(context: Context) {
            val intent = Intent(context, SystemEqService::class.java).setAction(ACTION_START)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, SystemEqService::class.java).setAction(ACTION_STOP)
            context.startService(intent)
        }

        fun toggleBypass(context: Context) {
            if (!_status.value.running) {
                start(context)
                return
            }
            val intent = Intent(context, SystemEqService::class.java).setAction(ACTION_TOGGLE_BYPASS)
            context.startService(intent)
        }

        fun setAbBypass(context: Context, bypass: Boolean) {
            if (!_status.value.running) return
            val intent = Intent(context, SystemEqService::class.java)
                .setAction(ACTION_SET_AB_BYPASS)
                .putExtra(EXTRA_AB_BYPASS, bypass)
            context.startService(intent)
        }

        fun refresh(context: Context) {
            if (!_status.value.running) return
            val intent = Intent(context, SystemEqService::class.java).setAction(ACTION_REFRESH_PROFILE)
            context.startService(intent)
        }

        fun setMode(context: Context, modeName: String) {
            DeviceProfileStore.saveActiveMode(context, modeName)
            if (!_status.value.running) {
                _status.value = _status.value.copy(activeMode = modeName)
                return
            }
            val intent = Intent(context, SystemEqService::class.java)
                .setAction(ACTION_SET_MODE)
                .putExtra(EXTRA_MODE, modeName)
            context.startService(intent)
        }

        fun hasDumpPermission(context: Context): Boolean =
            context.checkSelfPermission(Manifest.permission.DUMP) == PackageManager.PERMISSION_GRANTED

        fun probeCurrentOutput(context: Context): ConnectedAudioOutput {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                ?: return ConnectedAudioOutput("speaker:builtin", "Phone speaker", "Speaker")
            return DeviceProfileStore.detectActiveMediaOutput(am)
        }

        fun probeVolumePercent(context: Context): Int {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return 50
            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            val cur = am.getStreamVolume(AudioManager.STREAM_MUSIC).coerceIn(0, max)
            return ((cur.toDouble() / max.toDouble()) * 100.0).roundToInt().coerceIn(0, 100)
        }
    }

    private data class SessionChain(
        val dp: DynamicsProcessing,
        val fromDump: Boolean,
        var hasControl: Boolean = true,
        var reverb: PresetReverb? = null,
        @Suppress("DEPRECATION")
        var virtualizer: Virtualizer? = null
    )

    private lateinit var audioManager: AudioManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val sessionChains = linkedMapOf<Int, SessionChain>()
    private val dumpExecutor = Executors.newSingleThreadScheduledExecutor()
    private var dumpTask: ScheduledFuture<*>? = null

    private var eqEnabled = true
    private var abBypassActive = false
    private var autoSwitchEnabled = true
    private var activeMode = "Default"
    private var volumePercent = 50
    private var activeProfile: SavedEqProfile? = null
    private var dspConfig: DspRackConfig = DspRackConfig()
    private var connectedOutput = ConnectedAudioOutput("speaker:builtin", "Phone speaker", "Speaker")

    private val sessionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            if (action == ACTION_VOLUME_CHANGED) {
                handleVolumeChanged()
                return
            }
            val sessionId = intent.getIntExtra(AudioEffect.EXTRA_AUDIO_SESSION, -1)
            if (sessionId <= 0 || sessionId == AudioAbEngine.activeAbSessionId) return
            when (action) {
                AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION -> {
                    attachToSession(sessionId, fromDump = false)
                    applyProfileToAllSessions()
                    publishStatus()
                }
                AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION -> {
                    releaseSession(sessionId)
                    applyProfileToAllSessions()
                    publishStatus()
                }
            }
        }
    }

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
            refreshConnectedOutput()
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            refreshConnectedOutput()
        }
    }

    override fun onCreate() {
        super.onCreate()
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        createNotificationChannel()
        dspConfig = DspRackStore.load(this)
        autoSwitchEnabled = DeviceProfileStore.loadAutoSwitchEnabled(this)
        activeMode = DeviceProfileStore.loadActiveMode(this)
        volumePercent = currentMusicVolumePercent()
        connectedOutput = DeviceProfileStore.detectActiveMediaOutput(audioManager)
        loadActiveProfileFromStore()

        val filter = IntentFilter().apply {
            addAction(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION)
            addAction(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION)
            addAction(ACTION_VOLUME_CHANGED)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(sessionReceiver, filter, RECEIVER_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(sessionReceiver, filter)
        }
        audioManager.registerAudioDeviceCallback(deviceCallback, mainHandler)

        attachToSession(0, fromDump = false)
        autoMatchProfileIfEnabled()
        applyProfileToAllSessions()
        startEnhancedDumpPollingIfPermitted()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_TOGGLE_BYPASS -> {
                eqEnabled = !eqEnabled
                applyProfileToAllSessions()
            }
            ACTION_SET_AB_BYPASS -> {
                abBypassActive = intent.getBooleanExtra(EXTRA_AB_BYPASS, false)
                applyProfileToAllSessions()
            }
            ACTION_SET_MODE -> {
                activeMode = intent.getStringExtra(EXTRA_MODE)?.ifBlank { "Default" }
                    ?: DeviceProfileStore.loadActiveMode(this)
                volumePercent = currentMusicVolumePercent()
                resolveProfileForCurrentContext()
                applyProfileToAllSessions()
            }
            ACTION_REFRESH_PROFILE -> {
                dspConfig = DspRackStore.load(this)
                autoSwitchEnabled = DeviceProfileStore.loadAutoSwitchEnabled(this)
                activeMode = DeviceProfileStore.loadActiveMode(this)
                volumePercent = currentMusicVolumePercent()
                connectedOutput = DeviceProfileStore.detectActiveMediaOutput(audioManager)
                if (autoSwitchEnabled) {
                    resolveProfileForCurrentContext()
                } else {
                    loadActiveProfileFromStore()
                }
                applyProfileToAllSessions()
                startEnhancedDumpPollingIfPermitted()
            }
            else -> {
                dspConfig = DspRackStore.load(this)
                autoSwitchEnabled = DeviceProfileStore.loadAutoSwitchEnabled(this)
                activeMode = DeviceProfileStore.loadActiveMode(this)
                volumePercent = currentMusicVolumePercent()
                connectedOutput = DeviceProfileStore.detectActiveMediaOutput(audioManager)
                loadActiveProfileFromStore()
                autoMatchProfileIfEnabled()
                applyProfileToAllSessions()
                startEnhancedDumpPollingIfPermitted()
            }
        }
        startForeground(NOTIF_ID, buildNotification())
        publishStatus()
        return START_STICKY
    }

    override fun onDestroy() {
        dumpTask?.cancel(true)
        dumpExecutor.shutdownNow()
        runCatching { unregisterReceiver(sessionReceiver) }
        runCatching { audioManager.unregisterAudioDeviceCallback(deviceCallback) }
        sessionChains.values.forEach { releaseChain(it) }
        sessionChains.clear()
        _status.value = _status.value.copy(running = false, attachedSessionCount = 0)
        SystemEqTileService.requestRefresh(this)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /**
     * Reconciles active audio sessions from dumpsys: attaches newly discovered active sessions
     * AND prunes previously dump-discovered sessions that are no longer active.
     */
    private fun startEnhancedDumpPollingIfPermitted() {
        if (dumpTask != null || !hasDumpPermission(this)) return
        dumpTask = dumpExecutor.scheduleWithFixedDelay({
            runCatching {
                val proc = Runtime.getRuntime().exec(arrayOf("dumpsys", "media.audio_flinger"))
                val discovered = linkedSetOf<Int>()
                BufferedReader(InputStreamReader(proc.inputStream)).use { reader ->
                    var line: String?
                    while (reader.readLine().also { line = it } != null) {
                        val l = line ?: continue
                        if (l.contains("session", ignoreCase = true) &&
                            (l.contains("active", ignoreCase = true) || l.contains("track", ignoreCase = true))
                        ) {
                            SESSION_ID_REGEX.findAll(l).forEach { m ->
                                val sid = m.groupValues[1].toIntOrNull() ?: 0
                                if (sid > 0 && sid != AudioAbEngine.activeAbSessionId) discovered += sid
                            }
                        }
                    }
                }
                proc.destroy()
                mainHandler.post {
                    var changed = false
                    // Prune stale dump-discovered sessions that are no longer active
                    val staleIds = sessionChains.entries
                        .filter { it.key > 0 && it.value.fromDump && it.key !in discovered }
                        .map { it.key }
                    staleIds.forEach { sid ->
                        releaseSession(sid)
                        changed = true
                    }
                    // Attach newly discovered active sessions
                    discovered.forEach { sid ->
                        if (!sessionChains.containsKey(sid)) {
                            attachToSession(sid, fromDump = true)
                            changed = true
                        }
                    }
                    if (changed) {
                        applyProfileToAllSessions()
                        publishStatus()
                    }
                }
            }
        }, 2, 3, TimeUnit.SECONDS)
    }

    private fun currentMusicVolumePercent(): Int {
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val cur = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).coerceIn(0, max)
        return ((cur.toDouble() / max.toDouble()) * 100.0).roundToInt().coerceIn(0, 100)
    }

    private fun handleVolumeChanged() {
        val nextVol = currentMusicVolumePercent()
        if (nextVol == volumePercent) return
        volumePercent = nextVol
        val prevId = activeProfile?.id
        if (autoSwitchEnabled) {
            resolveProfileForCurrentContext()
        }
        if (activeProfile?.id != prevId || dspConfig.equalLoudnessEnabled) {
            applyProfileToAllSessions()
            updateNotification()
        }
        publishStatus()
    }

    private fun refreshConnectedOutput() {
        val next = DeviceProfileStore.detectActiveMediaOutput(audioManager)
        if (next.deviceKey != connectedOutput.deviceKey) {
            connectedOutput = next
            volumePercent = currentMusicVolumePercent()
            autoMatchProfileIfEnabled()
            applyProfileToAllSessions()
            updateNotification()
            publishStatus()
        }
    }

    private fun loadActiveProfileFromStore() {
        val profiles = DeviceProfileStore.loadProfiles(this)
        val activeId = DeviceProfileStore.loadActiveProfileId(this)
        val candidate = profiles.firstOrNull { it.id == activeId }
        activeProfile = DeviceProfileStore.validateProfileForContext(
            profile = candidate,
            deviceKey = connectedOutput.deviceKey,
            activeMode = activeMode,
            volumePercent = volumePercent
        )
    }

    private fun autoMatchProfileIfEnabled() {
        if (!autoSwitchEnabled) return
        resolveProfileForCurrentContext()
    }

    /**
     * Strictly resolves a profile for (connectedOutput, activeMode, volumePercent).
     * Explicitly clears activeProfile to null if no valid match exists so an unrelated
     * device or mode profile is never left applied.
     */
    private fun resolveProfileForCurrentContext() {
        val profiles = DeviceProfileStore.loadProfiles(this)
        val matched = DeviceProfileStore.resolveBestProfile(
            profiles = profiles,
            deviceKey = connectedOutput.deviceKey,
            activeMode = activeMode,
            volumePercent = volumePercent
        )
        activeProfile = matched
        DeviceProfileStore.savePrefs(this, matched?.id, dspConfig.limiterEnabled, autoSwitchEnabled)
    }

    private fun attachToSession(sessionId: Int, fromDump: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
        if (sessionId > 0 && sessionId == AudioAbEngine.activeAbSessionId) return
        if (sessionChains.containsKey(sessionId)) return
        runCatching {
            val initPreEq = DynamicsProcessing.Eq(true, true, BAND_FREQUENCIES.size).apply {
                for (i in BAND_FREQUENCIES.indices) {
                    setBand(i, DynamicsProcessing.EqBand(true, BAND_FREQUENCIES[i], 0f))
                }
            }
            val initMbc = DynamicsProcessing.Mbc(true, false, 2).apply {
                setBand(0, DynamicsProcessing.MbcBand(true, 100f, 10f, 80f, 1f, 0f, 6f, -90f, 1f, 0f, 0f))
                setBand(1, DynamicsProcessing.MbcBand(true, 20000f, 10f, 80f, 1f, 0f, 6f, -90f, 1f, 0f, 0f))
            }
            val cfg = DynamicsProcessing.Config.Builder(
                DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
                2,
                true, BAND_FREQUENCIES.size,
                true, 2,
                false, 0,
                true
            )
                .setPreEqAllChannelsTo(initPreEq)
                .setMbcAllChannelsTo(initMbc)
                .build()
            val dp = DynamicsProcessing(0, sessionId, cfg).apply {
                enabled = false
            }
            val chain = SessionChain(dp = dp, fromDump = fromDump, hasControl = dp.hasControl())
            dp.setControlStatusListener { _, controlGranted ->
                chain.hasControl = controlGranted
                mainHandler.post { publishStatus() }
            }
            sessionChains[sessionId] = chain
        }
    }

    private fun releaseChain(chain: SessionChain) {
        runCatching { chain.dp.release() }
        runCatching { chain.reverb?.release() }
        runCatching { chain.virtualizer?.release() }
    }

    private fun releaseSession(sessionId: Int) {
        sessionChains.remove(sessionId)?.let { releaseChain(it) }
    }

    private fun applyProfileToAllSessions() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
        val hasDedicatedPlayer = sessionChains.keys.any { it > 0 }
        val iterator = sessionChains.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            val forceDisable = abBypassActive || (entry.key == 0 && hasDedicatedPlayer)
            val ok = runCatching { applyProfileToChain(entry.key, entry.value, forceDisable) }.isSuccess
            if (!ok) {
                releaseChain(entry.value)
                iterator.remove()
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun applyProfileToChain(sessionId: Int, chain: SessionChain, forceDisable: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
        val dp = chain.dp
        chain.hasControl = runCatching { dp.hasControl() }.getOrDefault(false)
        val profile = activeProfile
        val cfg = dspConfig
        val shouldEnable = !forceDisable && eqEnabled && DspRackMath.hasAnyActiveEffect(profile, cfg)

        for (i in BAND_FREQUENCIES.indices) {
            val gain = if (shouldEnable) {
                DspRackMath.combinedBandGainDb(BAND_FREQUENCIES[i].toDouble(), profile, cfg, volumePercent)
                    .toFloat()
                    .coerceIn(-15f, 15f)
            } else 0f
            dp.setPreEqBandAllChannelsTo(i, DynamicsProcessing.EqBand(true, BAND_FREQUENCIES[i], gain))
        }

        val baseInputGain = if (shouldEnable) DspRackMath.computeInputGainDb(profile, cfg, volumePercent) else 0f
        val bal = cfg.channelBalance.coerceIn(-1f, 1f)
        val leftAtten = if (shouldEnable && bal > 0f) -12f * bal else 0f
        val rightAtten = if (shouldEnable && bal < 0f) -12f * abs(bal) else 0f
        dp.setInputGainbyChannel(0, baseInputGain + leftAtten)
        dp.setInputGainbyChannel(1, baseInputGain + rightAtten)

        val useMbcBass = shouldEnable && cfg.bassTunerEnabled && cfg.bassTunerMode != BassTunerMode.NATURAL
        val mbc = DynamicsProcessing.Mbc(true, useMbcBass, 2)
        if (useMbcBass) {
            val cutoff = cfg.bassTunerCutoffHz.coerceIn(60f, 200f)
            val isTransient = cfg.bassTunerMode == BassTunerMode.TRANSIENT
            val attack = if (isTransient) 5f else 35f
            val release = if (isTransient) 45f else 140f
            val ratio = if (isTransient) 2.4f else 3.0f
            val threshold = if (isTransient) -16f else -20f
            mbc.setBand(
                0,
                DynamicsProcessing.MbcBand(
                    true, cutoff, attack, release, ratio, threshold, 6f, -90f, 1f, 0f,
                    cfg.bassTunerPostGainDb.coerceIn(-9f, 9f)
                )
            )
            mbc.setBand(
                1,
                DynamicsProcessing.MbcBand(true, 20000f, 10f, 80f, 1f, 0f, 6f, -90f, 1f, 0f, 0f)
            )
        } else {
            mbc.setBand(0, DynamicsProcessing.MbcBand(true, 100f, 10f, 80f, 1f, 0f, 6f, -90f, 1f, 0f, 0f))
            mbc.setBand(1, DynamicsProcessing.MbcBand(true, 20000f, 10f, 80f, 1f, 0f, 6f, -90f, 1f, 0f, 0f))
        }
        dp.setMbcAllChannelsTo(mbc)

        val safePostGain = cfg.limiterPostGainDb.coerceIn(-6f, 6f)
        val safeThreshold = if (cfg.autoPreampEnabled && safePostGain > 0f) {
            cfg.limiterThresholdDb.coerceIn(-20f, -safePostGain - 0.1f)
        } else {
            cfg.limiterThresholdDb.coerceIn(-20f, 0f)
        }
        val limiter = DynamicsProcessing.Limiter(
            true,
            cfg.limiterEnabled && shouldEnable,
            0,
            cfg.limiterAttackMs.coerceIn(1f, 50f),
            cfg.limiterReleaseMs.coerceIn(10f, 300f),
            cfg.limiterRatio.coerceIn(1f, 10f),
            safeThreshold,
            safePostGain
        )
        dp.setLimiterAllChannelsTo(limiter)
        dp.enabled = shouldEnable

        val wantReverb = shouldEnable && cfg.reverbPreset != ReverbPresetOption.NONE
        if (wantReverb) {
            runCatching {
                val rev = chain.reverb ?: PresetReverb(0, sessionId).also { chain.reverb = it }
                rev.preset = cfg.reverbPreset.presetId
                rev.enabled = true
            }
        } else {
            chain.reverb?.let { rev -> runCatching { rev.enabled = false } }
        }

        val wantVirt = shouldEnable && cfg.virtualizerEnabled
        if (wantVirt) {
            runCatching {
                val virt = chain.virtualizer ?: Virtualizer(0, sessionId).also { chain.virtualizer = it }
                val str = (cfg.virtualizerStrength.coerceIn(0f, 1f) * 1000f).roundToInt().toShort()
                if (virt.strengthSupported) virt.setStrength(str)
                virt.enabled = true
            }
        } else {
            chain.virtualizer?.let { virt -> runCatching { virt.enabled = false } }
        }
    }

    private fun publishStatus() {
        val anyControl = sessionChains.values.isEmpty() || sessionChains.values.any { it.hasControl }
        _status.value = SystemEqStatus(
            running = true,
            eqEnabled = eqEnabled,
            limiterEnabled = dspConfig.limiterEnabled,
            autoSwitchEnabled = autoSwitchEnabled,
            connectedOutput = connectedOutput,
            activeMode = activeMode,
            volumePercent = volumePercent,
            activeProfile = activeProfile,
            attachedSessionCount = sessionChains.size,
            hasDumpPermission = hasDumpPermission(this),
            hasEffectControl = anyControl
        )
        SystemEqTileService.requestRefresh(this)
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            val ch = NotificationChannel(
                CHANNEL_ID,
                "System-Wide Equalizer",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Keeps Squig Native AutoEQ & DSP active across music apps"
                setShowBadge(false)
            }
            nm.createNotificationChannel(ch)
        }
    }

    private fun updateNotification() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(NOTIF_ID, buildNotification())
    }

    private fun buildNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val toggleIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, SystemEqService::class.java).setAction(ACTION_TOGGLE_BYPASS),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, SystemEqService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val tier = VolumeTier.forPercent(volumePercent)
        val title = if (eqEnabled && DspRackMath.hasAnyActiveEffect(activeProfile, dspConfig)) {
            "EQ Active · ${activeProfile?.name ?: "DSP Rack"}"
        } else {
            "Squig Native EQ · Bypassed"
        }
        val subtitle = "${connectedOutput.label} · $activeMode · ${tier.shortLabel} ($volumePercent%)"

        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        return builder
            .setSmallIcon(android.R.drawable.ic_lock_silent_mode_off)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .addAction(
                Notification.Action.Builder(
                    null,
                    if (eqEnabled) "Bypass" else "Enable",
                    toggleIntent
                ).build()
            )
            .addAction(
                Notification.Action.Builder(
                    null,
                    "Stop",
                    stopIntent
                ).build()
            )
            .build()
    }
}
