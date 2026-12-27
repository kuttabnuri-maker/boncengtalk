package com.example.service

import android.content.Context
import com.example.network.AudioOutputMode
import com.example.network.RiderRole
import com.example.network.TalkMode
import com.example.network.defaultDeviceDisplayName

data class StoredIntercomSettings(
    val riderName: String = defaultDeviceDisplayName(),
    val riderRole: RiderRole = RiderRole.RIDER,
    val motorName: String = "",
    val voxThreshold: Float = 0.18f,
    val talkMode: TalkMode = TalkMode.ALWAYS_ON_VOX,
    val audioOutputMode: AudioOutputMode = AudioOutputMode.AUTO_BLUETOOTH,
    val rogerBeepEnabled: Boolean = true,
    val volumeDownPttEnabled: Boolean = false,
    val autoDuckingEnabled: Boolean = true
)

/**
 * SharedPreferences-backed persistence for Rider Name, Role, Motor Name, and intercom preferences.
 * Reads synchronously on launch so Rider info appears immediately with zero UI flicker.
 */
class IntercomPreferences(context: Context) {

    companion object {
        private const val PREFS_NAME = "boncengtalk_rider_prefs"
        private const val KEY_RIDER_NAME = "rider_name"
        private const val KEY_RIDER_ROLE = "rider_role"
        private const val KEY_MOTOR_NAME = "motor_name"
        private const val KEY_VOX_THRESHOLD = "vox_threshold"
        private const val KEY_TALK_MODE = "talk_mode"
        private const val KEY_AUDIO_OUTPUT = "audio_output"
        private const val KEY_ROGER_BEEP = "roger_beep_enabled"
        private const val KEY_VOLUME_DOWN_PTT = "volume_down_ptt_enabled"
        private const val KEY_AUTO_DUCKING = "auto_ducking_enabled"
    }

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadSettings(): StoredIntercomSettings {
        val savedName = prefs.getString(KEY_RIDER_NAME, null)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: defaultDeviceDisplayName()

        val savedRole = RiderRole.fromCode(prefs.getString(KEY_RIDER_ROLE, RiderRole.RIDER.code))
        val savedMotor = prefs.getString(KEY_MOTOR_NAME, "")?.trim().orEmpty()

        val savedVox = prefs.getFloat(KEY_VOX_THRESHOLD, 0.18f).coerceIn(0f, 1f)

        val savedTalkMode = runCatching {
            TalkMode.valueOf(prefs.getString(KEY_TALK_MODE, TalkMode.ALWAYS_ON_VOX.name).orEmpty())
        }.getOrDefault(TalkMode.ALWAYS_ON_VOX)

        val savedAudioOutput = runCatching {
            AudioOutputMode.valueOf(
                prefs.getString(KEY_AUDIO_OUTPUT, AudioOutputMode.AUTO_BLUETOOTH.name).orEmpty()
            )
        }.getOrDefault(AudioOutputMode.AUTO_BLUETOOTH)

        return StoredIntercomSettings(
            riderName = savedName,
            riderRole = savedRole,
            motorName = savedMotor,
            voxThreshold = savedVox,
            talkMode = savedTalkMode,
            audioOutputMode = savedAudioOutput,
            rogerBeepEnabled = prefs.getBoolean(KEY_ROGER_BEEP, true),
            volumeDownPttEnabled = prefs.getBoolean(KEY_VOLUME_DOWN_PTT, false),
            autoDuckingEnabled = prefs.getBoolean(KEY_AUTO_DUCKING, true)
        )
    }

    fun saveRiderName(name: String) {
        val sanitized = name.trim().take(24)
        prefs.edit().putString(KEY_RIDER_NAME, sanitized).apply()
    }

    fun saveRiderRole(role: RiderRole) {
        prefs.edit().putString(KEY_RIDER_ROLE, role.code).apply()
    }

    fun saveMotorName(motorName: String) {
        val sanitized = motorName.trim().take(32)
        prefs.edit().putString(KEY_MOTOR_NAME, sanitized).apply()
    }

    fun saveVoxThreshold(threshold: Float) {
        prefs.edit().putFloat(KEY_VOX_THRESHOLD, threshold.coerceIn(0f, 1f)).apply()
    }

    fun saveTalkMode(mode: TalkMode) {
        prefs.edit().putString(KEY_TALK_MODE, mode.name).apply()
    }

    fun saveAudioOutputMode(mode: AudioOutputMode) {
        prefs.edit().putString(KEY_AUDIO_OUTPUT, mode.name).apply()
    }

    fun saveRogerBeepEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ROGER_BEEP, enabled).apply()
    }

    fun saveVolumeDownPttEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_VOLUME_DOWN_PTT, enabled).apply()
    }

    fun saveAutoDuckingEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_DUCKING, enabled).apply()
    }
}
