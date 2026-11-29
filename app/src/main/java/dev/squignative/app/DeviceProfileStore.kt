package dev.squignative.app

import android.content.Context
import android.media.AudioDeviceInfo
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class ConnectedAudioOutput(
    val deviceKey: String,
    val label: String,
    val transport: String // "Bluetooth", "USB-C", "3.5 mm", "Speaker"
)

enum class VolumeTier(
    val shortLabel: String,
    val rangeLabel: String,
    val minPercent: Int,
    val maxPercent: Int
) {
    ANY("Any vol", "0–100%", 0, 100),
    LOW("Low", "0–35%", 0, 35),
    MEDIUM("Mid", "36–70%", 36, 70),
    HIGH("High", "71–100%", 71, 100);

    fun matches(volumePercent: Int): Boolean = volumePercent in minPercent..maxPercent

    companion object {
        fun forPercent(percent: Int): VolumeTier = when {
            percent <= 35 -> LOW
            percent <= 70 -> MEDIUM
            else -> HIGH
        }
    }
}

data class SavedEqProfile(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val preampDb: Double,
    val filters: List<PeqFilter>,
    val boundDeviceKey: String? = null,
    val boundDeviceLabel: String? = null,
    val modeName: String = "Default",
    val volumeTier: VolumeTier = VolumeTier.ANY
)

object DeviceProfileStore {
    private const val PROFILES_FILE = "system_eq_profiles_v1.json"
    private const val PREFS = "squig_system_eq_prefs"

    val DEFAULT_MODES = listOf("Default", "ANC On", "ANC Off", "Transparency", "Bass", "Vocal")

    fun describeDevice(device: AudioDeviceInfo): ConnectedAudioOutput? {
        val rawName = device.productName?.toString()?.trim().orEmpty()
        return when (device.type) {
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_BLE_SPEAKER,
            AudioDeviceInfo.TYPE_HEARING_AID -> {
                val label = rawName.ifBlank { "Bluetooth audio" }
                ConnectedAudioOutput("bt:${label.lowercase()}", label, "Bluetooth")
            }
            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_USB_DEVICE,
            AudioDeviceInfo.TYPE_USB_ACCESSORY -> {
                val label = rawName.ifBlank { "USB-C audio" }
                ConnectedAudioOutput("usb:${label.lowercase()}", label, "USB-C")
            }
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> {
                ConnectedAudioOutput("wired:3.5mm", "3.5 mm Wired", "3.5 mm")
            }
            else -> null
        }
    }

    fun detectPreferredOutput(devices: Array<AudioDeviceInfo>): ConnectedAudioOutput {
        // Priority: Bluetooth > USB-C > 3.5 mm Wired > Built-in Speaker
        val mapped = devices.filter { it.isSink }.mapNotNull(::describeDevice)
        mapped.firstOrNull { it.transport == "Bluetooth" }?.let { return it }
        mapped.firstOrNull { it.transport == "USB-C" }?.let { return it }
        mapped.firstOrNull { it.transport == "3.5 mm" }?.let { return it }
        return ConnectedAudioOutput("speaker:builtin", "Phone speaker", "Speaker")
    }

    /**
     * Resolves the most specific profile for the current (device, mode, volumePercent):
     * 1. Device + exact Mode + exact VolumeTier (Low/Mid/High)
     * 2. Device + exact Mode + Any volume
     * 3. Device + Default mode + exact VolumeTier
     * 4. Device + Default mode + Any volume
     * 5. Global (unbound) + exact Mode + exact VolumeTier
     * 6. Global (unbound) + exact Mode + Any volume
     * 7. Fallback activeProfileId
     */
    fun resolveBestProfile(
        profiles: List<SavedEqProfile>,
        deviceKey: String,
        activeMode: String,
        volumePercent: Int,
        fallbackProfileId: String?
    ): SavedEqProfile? {
        val deviceProfiles = profiles.filter { it.boundDeviceKey == deviceKey }
        if (deviceProfiles.isNotEmpty()) {
            deviceProfiles.firstOrNull {
                it.modeName.equals(activeMode, ignoreCase = true) &&
                    it.volumeTier != VolumeTier.ANY && it.volumeTier.matches(volumePercent)
            }?.let { return it }

            deviceProfiles.firstOrNull {
                it.modeName.equals(activeMode, ignoreCase = true) && it.volumeTier == VolumeTier.ANY
            }?.let { return it }

            deviceProfiles.firstOrNull {
                it.modeName.equals("Default", ignoreCase = true) &&
                    it.volumeTier != VolumeTier.ANY && it.volumeTier.matches(volumePercent)
            }?.let { return it }

            deviceProfiles.firstOrNull {
                it.volumeTier != VolumeTier.ANY && it.volumeTier.matches(volumePercent)
            }?.let { return it }

            deviceProfiles.firstOrNull {
                it.modeName.equals("Default", ignoreCase = true)
            }?.let { return it }

            return deviceProfiles.first()
        }

        // Check global (unbound) profiles matching mode & volume tier
        val globalProfiles = profiles.filter { it.boundDeviceKey == null }
        globalProfiles.firstOrNull {
            it.modeName.equals(activeMode, ignoreCase = true) &&
                it.volumeTier != VolumeTier.ANY && it.volumeTier.matches(volumePercent)
        }?.let { return it }

        globalProfiles.firstOrNull {
            it.modeName.equals(activeMode, ignoreCase = true) && it.volumeTier == VolumeTier.ANY
        }?.let { return it }

        globalProfiles.firstOrNull {
            it.volumeTier != VolumeTier.ANY && it.volumeTier.matches(volumePercent)
        }?.let { return it }

        return profiles.firstOrNull { it.id == fallbackProfileId } ?: profiles.firstOrNull()
    }

    fun loadProfiles(context: Context): List<SavedEqProfile> {
        val file = File(context.filesDir, PROFILES_FILE)
        if (!file.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(file.readText(Charsets.UTF_8))
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val fArr = obj.optJSONArray("filters") ?: JSONArray()
                    val filters = buildList {
                        for (j in 0 until fArr.length()) {
                            val f = fArr.optJSONObject(j) ?: continue
                            val type = runCatching {
                                FilterType.valueOf(f.optString("type", FilterType.PK.name))
                            }.getOrDefault(FilterType.PK)
                            add(
                                PeqFilter(
                                    index = f.optInt("index", j + 1),
                                    frequencyHz = f.optDouble("frequencyHz", 1000.0),
                                    gainDb = f.optDouble("gainDb", 0.0),
                                    q = f.optDouble("q", 1.41),
                                    type = type
                                )
                            )
                        }
                    }
                    val tier = runCatching {
                        VolumeTier.valueOf(obj.optString("volumeTier", VolumeTier.ANY.name))
                    }.getOrDefault(VolumeTier.ANY)
                    add(
                        SavedEqProfile(
                            id = obj.optString("id", UUID.randomUUID().toString()),
                            name = obj.optString("name", "EQ Profile"),
                            preampDb = obj.optDouble("preampDb", 0.0),
                            filters = filters,
                            boundDeviceKey = obj.optString("boundDeviceKey").takeIf { it.isNotBlank() },
                            boundDeviceLabel = obj.optString("boundDeviceLabel").takeIf { it.isNotBlank() },
                            modeName = obj.optString("modeName", "Default").ifBlank { "Default" },
                            volumeTier = tier
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun saveProfiles(context: Context, profiles: List<SavedEqProfile>) {
        val arr = JSONArray()
        profiles.forEach { p ->
            val fArr = JSONArray()
            p.filters.forEach { f ->
                fArr.put(
                    JSONObject()
                        .put("index", f.index)
                        .put("frequencyHz", f.frequencyHz)
                        .put("gainDb", f.gainDb)
                        .put("q", f.q)
                        .put("type", f.type.name)
                )
            }
            arr.put(
                JSONObject()
                    .put("id", p.id)
                    .put("name", p.name)
                    .put("preampDb", p.preampDb)
                    .put("filters", fArr)
                    .put("boundDeviceKey", p.boundDeviceKey ?: "")
                    .put("boundDeviceLabel", p.boundDeviceLabel ?: "")
                    .put("modeName", p.modeName)
                    .put("volumeTier", p.volumeTier.name)
            )
        }
        val file = File(context.filesDir, PROFILES_FILE)
        val tmp = File(context.filesDir, "$PROFILES_FILE.tmp")
        tmp.writeText(arr.toString(), Charsets.UTF_8)
        if (!tmp.renameTo(file)) {
            file.writeText(arr.toString(), Charsets.UTF_8)
            tmp.delete()
        }
    }

    fun savePrefs(
        context: Context,
        activeProfileId: String?,
        limiterEnabled: Boolean,
        autoSwitchEnabled: Boolean
    ) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString("active_profile_id", activeProfileId ?: "")
            .putBoolean("limiter_enabled", limiterEnabled)
            .putBoolean("auto_switch_enabled", autoSwitchEnabled)
            .apply()
    }

    fun saveActiveMode(context: Context, modeName: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString("active_mode", modeName.ifBlank { "Default" })
            .apply()
    }

    fun loadActiveMode(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString("active_mode", "Default")
            ?.ifBlank { "Default" } ?: "Default"

    fun loadActiveProfileId(context: Context): String? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString("active_profile_id", null)
            ?.takeIf { it.isNotBlank() }

    fun loadLimiterEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean("limiter_enabled", true)

    fun loadAutoSwitchEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean("auto_switch_enabled", true)
}
