package dev.squignative.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.audiofx.AudioEffect
import android.media.audiofx.DynamicsProcessing
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.exp
import kotlin.math.ln

data class SystemEqStatus(
    val running: Boolean = false,
    val eqEnabled: Boolean = true,
    val limiterEnabled: Boolean = true,
    val autoSwitchEnabled: Boolean = true,
    val connectedOutput: ConnectedAudioOutput = ConnectedAudioOutput("speaker:builtin", "Phone speaker", "Speaker"),
    val activeProfile: SavedEqProfile? = null,
    val attachedSessionCount: Int = 0
)

/**
 * Wavelet / Poweramp-style System-Wide Equalizer Foreground Service.
 * - Attaches 31-band DynamicsProcessing (PreEq + InputGain preamp + Limiter) to active player
 *   audio sessions (Spotify, YouTube Music, local players) plus global output mix fallback.
 * - Monitors Bluetooth, USB-C, and 3.5 mm outputs via AudioDeviceCallback and auto-switches
 *   to the bound EQ profile whenever a known device connects.
 */
class SystemEqService : Service() {
    companion object {
        private const val CHANNEL_ID = "squig_system_eq"
        private const val NOTIF_ID = 4201

        const val ACTION_START = "dev.squignative.app.action.START_EQ"
        const val ACTION_STOP = "dev.squignative.app.action.STOP_EQ"
        const val ACTION_TOGGLE_BYPASS = "dev.squignative.app.action.TOGGLE_BYPASS"
        const val ACTION_REFRESH_PROFILE = "dev.squignative.app.action.REFRESH_PROFILE"

        // 31-band ISO-style log-spaced frequencies (20 Hz to 18 kHz) for smooth DynamicsProcessing curve matching
        private val BAND_FREQUENCIES: FloatArray = FloatArray(31) { i ->
            (20.0 * exp(i.toDouble() / 30.0 * ln(18000.0 / 20.0))).toFloat()
        }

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

        fun refresh(context: Context) {
            if (!_status.value.running) return
            val intent = Intent(context, SystemEqService::class.java).setAction(ACTION_REFRESH_PROFILE)
            context.startService(intent)
        }

        fun probeCurrentOutput(context: Context): ConnectedAudioOutput {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                ?: return ConnectedAudioOutput("speaker:builtin", "Phone speaker", "Speaker")
            return DeviceProfileStore.detectPreferredOutput(am.getDevices(AudioManager.GET_DEVICES_OUTPUTS))
        }
    }

    private lateinit var audioManager: AudioManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val sessionEffects = linkedMapOf<Int, DynamicsProcessing>()

    private var eqEnabled = true
    private var limiterEnabled = true
    private var autoSwitchEnabled = true
    private var activeProfile: SavedEqProfile? = null
    private var connectedOutput = ConnectedAudioOutput("speaker:builtin", "Phone speaker", "Speaker")

    private val sessionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            val sessionId = intent.getIntExtra(AudioEffect.EXTRA_AUDIO_SESSION, -1)
            if (sessionId <= 0) return
            when (action) {
                AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION -> {
                    attachToSession(sessionId)
                    publishStatus()
                }
                AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION -> {
                    releaseSession(sessionId)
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
        limiterEnabled = DeviceProfileStore.loadLimiterEnabled(this)
        autoSwitchEnabled = DeviceProfileStore.loadAutoSwitchEnabled(this)
        loadActiveProfileFromStore()
        connectedOutput = DeviceProfileStore.detectPreferredOutput(
            audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        )

        val filter = IntentFilter().apply {
            addAction(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION)
            addAction(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(sessionReceiver, filter, RECEIVER_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(sessionReceiver, filter)
        }
        audioManager.registerAudioDeviceCallback(deviceCallback, mainHandler)

        // Attach to global output mix (session 0) as universal fallback for 3.5mm / USB-C / BT
        attachToSession(0)
        autoMatchDeviceProfileIfEnabled()
        applyProfileToAllSessions()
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
            ACTION_REFRESH_PROFILE -> {
                limiterEnabled = DeviceProfileStore.loadLimiterEnabled(this)
                autoSwitchEnabled = DeviceProfileStore.loadAutoSwitchEnabled(this)
                loadActiveProfileFromStore()
                applyProfileToAllSessions()
            }
            else -> {
                limiterEnabled = DeviceProfileStore.loadLimiterEnabled(this)
                autoSwitchEnabled = DeviceProfileStore.loadAutoSwitchEnabled(this)
                loadActiveProfileFromStore()
                autoMatchDeviceProfileIfEnabled()
                applyProfileToAllSessions()
            }
        }
        startForeground(NOTIF_ID, buildNotification())
        publishStatus()
        return START_STICKY
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(sessionReceiver) }
        runCatching { audioManager.unregisterAudioDeviceCallback(deviceCallback) }
        sessionEffects.values.forEach { dp -> runCatching { dp.release() } }
        sessionEffects.clear()
        _status.value = _status.value.copy(running = false, attachedSessionCount = 0)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun refreshConnectedOutput() {
        val next = DeviceProfileStore.detectPreferredOutput(
            audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        )
        if (next.deviceKey != connectedOutput.deviceKey) {
            connectedOutput = next
            autoMatchDeviceProfileIfEnabled()
            applyProfileToAllSessions()
            updateNotification()
            publishStatus()
        }
    }

    private fun loadActiveProfileFromStore() {
        val profiles = DeviceProfileStore.loadProfiles(this)
        val activeId = DeviceProfileStore.loadActiveProfileId(this)
        activeProfile = profiles.firstOrNull { it.id == activeId } ?: profiles.firstOrNull()
    }

    private fun autoMatchDeviceProfileIfEnabled() {
        if (!autoSwitchEnabled) return
        val profiles = DeviceProfileStore.loadProfiles(this)
        val matched = profiles.firstOrNull { it.boundDeviceKey == connectedOutput.deviceKey }
        if (matched != null) {
            activeProfile = matched
            DeviceProfileStore.savePrefs(this, matched.id, limiterEnabled, autoSwitchEnabled)
        }
    }

    private fun attachToSession(sessionId: Int) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
        if (sessionEffects.containsKey(sessionId)) return
        runCatching {
            val cfg = DynamicsProcessing.Config.Builder(
                DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
                2,
                true, BAND_FREQUENCIES.size,
                false, 0,
                false, 0,
                true
            ).build()
            val dp = DynamicsProcessing(0, sessionId, cfg).apply {
                enabled = eqEnabled && activeProfile != null
            }
            sessionEffects[sessionId] = dp
            applyProfileToEffect(dp)
        }
    }

    private fun releaseSession(sessionId: Int) {
        sessionEffects.remove(sessionId)?.let { dp -> runCatching { dp.release() } }
    }

    private fun applyProfileToAllSessions() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
        val iterator = sessionEffects.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            val ok = runCatching { applyProfileToEffect(entry.value) }.isSuccess
            if (!ok) {
                runCatching { entry.value.release() }
                iterator.remove()
            }
        }
    }

    private fun applyProfileToEffect(dp: DynamicsProcessing) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
        val profile = activeProfile
        val shouldEnable = eqEnabled && profile != null
        val preEq = DynamicsProcessing.Eq(true, shouldEnable, BAND_FREQUENCIES.size)
        for (i in BAND_FREQUENCIES.indices) {
            val gain = if (shouldEnable && profile != null) {
                EqGenerator.combinedResponseDb(BAND_FREQUENCIES[i].toDouble(), profile.filters)
                    .toFloat()
                    .coerceIn(-15f, 15f)
            } else 0f
            preEq.setBand(i, DynamicsProcessing.EqBand(true, BAND_FREQUENCIES[i], gain))
        }
        dp.setPreEqAllChannelsTo(preEq)
        dp.setInputGainAllChannelsTo(if (shouldEnable && profile != null) profile.preampDb.toFloat() else 0f)
        val limiter = DynamicsProcessing.Limiter(
            true,
            limiterEnabled && shouldEnable,
            0,
            1f,
            40f,
            10f,
            -0.5f,
            0f
        )
        dp.setLimiterAllChannelsTo(limiter)
        dp.enabled = shouldEnable
    }

    private fun publishStatus() {
        _status.value = SystemEqStatus(
            running = true,
            eqEnabled = eqEnabled,
            limiterEnabled = limiterEnabled,
            autoSwitchEnabled = autoSwitchEnabled,
            connectedOutput = connectedOutput,
            activeProfile = activeProfile,
            attachedSessionCount = sessionEffects.size
        )
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            val ch = NotificationChannel(
                CHANNEL_ID,
                "System-Wide Equalizer",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Keeps Squig Native AutoEQ active across music apps"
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
        val title = if (eqEnabled && activeProfile != null) {
            "EQ Active · ${activeProfile!!.name}"
        } else {
            "Squig Native EQ · Bypassed"
        }
        val subtitle = "${connectedOutput.transport} · ${connectedOutput.label}"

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
