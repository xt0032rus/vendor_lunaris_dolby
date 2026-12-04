/* SPDX-License-Identifier: Apache-2.0 */
package org.lunaris.dolby.data

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import org.json.JSONObject
import org.lunaris.dolby.DolbyConstants
import org.lunaris.dolby.domain.models.AdvancedParameter

/** Versioned settings backup. No firmware, audio libraries, or downloaded catalogue cache. */
class SettingsBackupManager(private val context: Context) {
    companion object {
        const val MAX_BYTES = 1024 * 1024
        private const val FORMAT = "lunaris-dolby-settings"
        private val FIXED = setOf("dolby_prefs", "presets", "app_profiles", "autoeq_prefs")
        fun allowedFile(name: String): Boolean = name in FIXED ||
            name.matches(Regex("profile_[0-6]")) ||
            name.matches(Regex("device_state_(bt_[A-Za-z0-9_]{1,80}|wired_headphones|usb_audio|builtin_speaker|device_type_[0-9]{1,3})"))
    }

    private fun fileNames(): Set<String> {
        val saved = context.filesDir.parentFile?.resolve("shared_prefs")?.listFiles().orEmpty()
            .filter { it.name.endsWith(".xml") }.map { it.name.removeSuffix(".xml") }.filter(::allowedFile)
        return saved.toSet() + FIXED + (0..6).map { "profile_$it" }
    }

    fun export(uri: Uri) = synchronized(SettingsTransferState.lock) { exportLocked(uri) }

    private fun exportLocked(uri: Uri) {
        val files = JSONObject()
        for (name in fileNames().sorted()) {
            val values = JSONObject()
            for ((key, value) in context.getSharedPreferences(name, Context.MODE_PRIVATE).all) {
                val type = when (value) {
                    is Boolean -> "boolean"
                    is Int -> "int"
                    is String -> "string"
                    else -> error("Unsupported preference type: $name/$key")
                }
                values.put(key, JSONObject().put("type", type).put("value", value))
            }
            files.put(name, values)
        }
        val json = JSONObject().put("format", FORMAT).put("version", 1).put("preferences", files).toString(2)
        // Validate our own snapshot as well; never export an unusable backup silently.
        decode(json)
        val bytes = json.toByteArray(Charsets.UTF_8)
        require(bytes.size <= MAX_BYTES) { "Backup exceeds 1 MiB" }
        context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes) }
            ?: error("Cannot open backup document")
    }

    fun restore(uri: Uri) = synchronized(SettingsTransferState.lock) { restoreLocked(uri) }

    private fun restoreLocked(uri: Uri) {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readNBytes(MAX_BYTES + 1) }
            ?: error("Cannot open backup document")
        require(bytes.size <= MAX_BYTES) { "Backup exceeds 1 MiB" }
        val incoming = decode(bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF"))
        val names = fileNames() + incoming.keys
        val previous = names.associateWith { context.getSharedPreferences(it, Context.MODE_PRIVATE).all.toMap() }
        check(!SettingsTransferState.restoring) { "Restore already in progress" }
        SettingsTransferState.restoring = true
        try {
            // Commit the global selection last, once its profiles and presets are present.
            for (name in names.sortedBy { it == "dolby_prefs" }) {
                write(name, incoming[name].orEmpty())
            }
        } catch (e: Exception) {
            var rollbackFailed = false
            for ((name, values) in previous) {
                try { write(name, values) } catch (_: Exception) { rollbackFailed = true }
            }
            if (rollbackFailed) error("Restore and rollback failed; original backup must be retained")
            throw e
        } finally {
            SettingsTransferState.restoring = false
            SettingsTransferState.revision.value += 1
        }
    }

    private fun write(name: String, values: Map<String, *>) {
        val editor = context.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear()
        for ((key, value) in values) when (value) {
            is Boolean -> editor.putBoolean(key, value)
            is Int -> editor.putInt(key, value)
            is String -> editor.putString(key, value)
            else -> error("Unsupported value")
        }
        check(editor.commit()) { "Could not save $name" }
    }

    internal fun decode(json: String): Map<String, Map<String, Any>> {
        val root = JSONObject(json)
        require(root.getString("format") == FORMAT && root.get("version") == 1) { "Unsupported backup format" }
        val files = root.getJSONObject("preferences")
        require(files.length() in 1..256 && files.has("dolby_prefs")) { "Invalid settings collection" }
        return files.keys().asSequence().associateWith { name ->
            require(allowedFile(name)) { "Invalid preference file" }
            val values = files.getJSONObject(name)
            require(values.length() <= 2000) { "Too many preferences" }
            values.keys().asSequence().associateWith { key ->
                require(key.length in 1..256) { "Invalid preference key" }
                val entry = values.getJSONObject(key)
                val value = entry.get("value")
                val decoded: Any = when (entry.getString("type")) {
                    "boolean" -> { require(value is Boolean); value }
                    "int" -> { require(value is Int); value }
                    "string" -> { require(value is String && value.length <= 16000); value }
                    else -> error("Unsupported preference type")
                }
                validate(name, key, decoded)
                decoded
            }
        }
    }

    private fun validate(file: String, key: String, value: Any) {
        val booleanKeys = setOf("dolby_virtualizer", "dolby_spk_virtualizer", "dolby_dialogue_enabled",
            "dolby_bass", "dolby_mid", "dolby_treble", "dolby_volume")
        val intRanges = mapOf("dolby_stereo_widening" to 0..160, "dolby_dialogue_amount" to 0..16,
            "dolby_bass_level" to 0..100, "dolby_mid_level" to 0..100, "dolby_treble_level" to 0..100,
            "dolby_bass_curve" to 0..2)
        fun gains(text: String, count: Int? = null) {
            val parts = text.split(",")
            require(parts.size in setOf(10, 15, 20) && (count == null || parts.size == count)) { "Invalid EQ band count" }
            require(parts.all { it.toIntOrNull() in -150..150 }) { "Invalid EQ gain" }
        }
        when {
            file == "dolby_prefs" -> when (key) {
                "app_profile_original_profile" -> require(value is Int && value in -1..6)
                DolbyConstants.PREF_PROFILE -> require(value is String && value.toIntOrNull() in 0..6)
                DolbyConstants.PREF_BAND_MODE -> require(value is String && value in setOf("10", "15", "20"))
                DolbyConstants.PREF_ENABLE, DolbyConstants.PREF_EQ_HEADROOM,
                DolbyConstants.PREF_PRESETS_MIGRATED, DolbyConstants.PREF_DEVICE_STATE_MEMORY,
                "app_profile_monitoring_enabled", "app_profile_headphone_only", "app_profile_show_toasts" ->
                    require(value is Boolean) { "Expected boolean setting" }
                // Preserve older optional UI settings; current HAL inputs are checked explicitly above.
                else -> Unit
            }
            file == "presets" -> {
                require(value is String)
                val parts = value.split("|")
                require(parts.size in 1..2)
                val count = if (parts.size == 2) parts[1].toIntOrNull() else null
                if (parts.size == 2) require(count in setOf(10, 15, 20))
                gains(parts[0], count)
            }
            file == "app_profiles" -> require(value is Int && value in -1..6)
            file == "autoeq_prefs" -> require(key == "last_applied_id" && value is String)
            file.startsWith("profile_") -> when {
                key == DolbyConstants.PREF_PRESET -> { require(value is String); gains(value, 20) }
                key == DolbyConstants.PREF_IEQ -> require(value is String && value.toIntOrNull() in 0..3)
                key in booleanKeys -> require(value is Boolean)
                key in intRanges -> require(value is Int && value in intRanges.getValue(key))
                key.startsWith("advanced_") -> {
                    val setting = AdvancedParameter.values().firstOrNull { it.preferenceKey == key }
                        ?: error("Unknown processing parameter")
                    require(value is Int && value in 0..setting.maximum)
                }
                else -> error("Unknown profile setting")
            }
            file.startsWith("device_state_") -> when (key) {
                "display_name" -> require(value is String)
                "eq_gains" -> { require(value is String); gains(value, 20) }
                "snapshot_version" -> require(value is Int && value == DeviceStateManager.SNAPSHOT_VERSION)
                "profile" -> require(value is Int && value in 0..6)
                "eq_band_count" -> require(value is Int && value == 20)
                "ieq" -> require(value is Int && value in 0..3)
                "bass_curve" -> require(value is Int && value in 0..2)
                "bass_level", "mid_level", "treble_level" -> require(value is Int && value in 0..100)
                "dialogue_amt" -> require(value is Int && value in 0..16)
                "stereo" -> require(value is Int && value in 0..160)
                "enabled", "hp_virt", "spk_virt", "dialogue", "bass_enabled", "mid_enabled", "treble_enabled",
                "volume", "reset_pending", "forgotten" -> require(value is Boolean)
                else -> {
                    val setting = AdvancedParameter.values().firstOrNull { it.preferenceKey == key }
                        ?: error("Unknown device setting")
                    require(value is Int && value in 0..setting.maximum)
                }
            }
        }
    }
}
