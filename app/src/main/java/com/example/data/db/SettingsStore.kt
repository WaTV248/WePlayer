package com.example.data.db

import android.content.Context
import android.view.KeyEvent
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.AppOrientationMode
import com.example.data.model.AppSettings
import com.example.data.model.AspectRatioMode
import com.example.data.model.AudioChannelMode
import com.example.data.model.ChannelSortMode
import com.example.data.model.DecoderEngine
import com.example.data.model.RecordingStorageMode
import com.example.data.model.RemoteAction
import com.example.data.model.RemoteButtonMapping
import com.example.data.model.VisualStylePreset
import com.example.data.model.defaultRemoteMappings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONObject

private val Context.dataStore by preferencesDataStore(name = "layartv_settings")

class SettingsStore(private val context: Context) {

    private object Keys {
        val VISUAL_STYLE = stringPreferencesKey("visual_style")
        val ORIENTATION_MODE = stringPreferencesKey("orientation_mode")
        val WHITE_LOGO_BOX = booleanPreferencesKey("white_logo_box")
        val ONLINE_LOGO_FALLBACK = booleanPreferencesKey("online_logo_fallback")
        val CHANNEL_SORT = stringPreferencesKey("channel_sort")
        val SHOW_CH_NUMBERS = booleanPreferencesKey("show_ch_numbers")
        val DEFAULT_DECODER = stringPreferencesKey("default_decoder")
        val DEFAULT_ASPECT = stringPreferencesKey("default_aspect")
        val DEFAULT_AUDIO_MODE = stringPreferencesKey("default_audio_mode")
        val PREFER_AD = booleanPreferencesKey("prefer_ad")
        val SHOW_TECH_BADGES = booleanPreferencesKey("show_tech_badges")
        val OSD_TIMEOUT_SEC = intPreferencesKey("osd_timeout_sec")
        val RECORDING_MODE = stringPreferencesKey("recording_mode")
        val INTERNAL_SAF_URI = stringPreferencesKey("internal_saf_uri")
        val EXTERNAL_SAF_URI = stringPreferencesKey("external_saf_uri")
        val PLAYLIST_REFRESH_MIN = intPreferencesKey("playlist_refresh_min")
        val EPG_OFFSET_HOURS = intPreferencesKey("epg_offset_hours")
        val EPG_REFRESH_HOURS = intPreferencesKey("epg_refresh_hours")
        val PARENTAL_ENABLED = booleanPreferencesKey("parental_enabled")
        val PARENTAL_PIN = stringPreferencesKey("parental_pin")
        val PARENTAL_MIN_AGE = intPreferencesKey("parental_min_age")
        val ALLOW_INVALID_SSL = booleanPreferencesKey("allow_invalid_ssl")
        val MEDIA_SESSION_ENABLED = booleanPreferencesKey("media_session_enabled")
        val REMOTE_MAPPINGS_JSON = stringPreferencesKey("remote_mappings_json")
    }

    val settingsFlow: Flow<AppSettings> = context.dataStore.data.map { prefs ->
        readFromPrefs(prefs)
    }

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        context.dataStore.edit { prefs ->
            val current = readFromPrefs(prefs)
            val next = transform(current)
            prefs[Keys.VISUAL_STYLE] = next.visualStyle.id
            prefs[Keys.ORIENTATION_MODE] = next.orientationMode.id
            prefs[Keys.WHITE_LOGO_BOX] = next.showWhiteLogoBox
            prefs[Keys.ONLINE_LOGO_FALLBACK] = next.enableOnlineLogoFallback
            prefs[Keys.CHANNEL_SORT] = next.channelSortMode.id
            prefs[Keys.SHOW_CH_NUMBERS] = next.showChannelNumbers
            prefs[Keys.DEFAULT_DECODER] = next.defaultDecoder.id
            prefs[Keys.DEFAULT_ASPECT] = next.defaultAspectRatio.id
            prefs[Keys.DEFAULT_AUDIO_MODE] = next.defaultAudioChannelMode.id
            prefs[Keys.PREFER_AD] = next.preferAudioDescription
            prefs[Keys.SHOW_TECH_BADGES] = next.showTechBadgesInOsd
            prefs[Keys.OSD_TIMEOUT_SEC] = next.osdTimeoutSeconds
            prefs[Keys.RECORDING_MODE] = next.recordingStorageMode.id
            prefs[Keys.INTERNAL_SAF_URI] = next.internalSafTreeUri
            prefs[Keys.EXTERNAL_SAF_URI] = next.externalSafTreeUri
            prefs[Keys.PLAYLIST_REFRESH_MIN] = next.playlistAutoRefreshMinutes
            prefs[Keys.EPG_OFFSET_HOURS] = next.epgTimeOffsetHours
            prefs[Keys.EPG_REFRESH_HOURS] = next.epgAutoRefreshHours
            prefs[Keys.PARENTAL_ENABLED] = next.parentalLockEnabled
            prefs[Keys.PARENTAL_PIN] = next.parentalPin
            prefs[Keys.PARENTAL_MIN_AGE] = next.parentalMinAgeRating
            prefs[Keys.ALLOW_INVALID_SSL] = next.allowInvalidSsl
            prefs[Keys.MEDIA_SESSION_ENABLED] = next.mediaSessionEnabled
            prefs[Keys.REMOTE_MAPPINGS_JSON] = encodeMappings(next.remoteMappings)
        }
    }

    private fun readFromPrefs(prefs: Preferences): AppSettings {
        return AppSettings(
            visualStyle = VisualStylePreset.entries.firstOrNull {
                it.id == prefs[Keys.VISUAL_STYLE]
            } ?: VisualStylePreset.MARBLE_GOLD,
            orientationMode = AppOrientationMode.entries.firstOrNull {
                it.id == prefs[Keys.ORIENTATION_MODE]
            } ?: AppOrientationMode.AUTO,
            showWhiteLogoBox = prefs[Keys.WHITE_LOGO_BOX] ?: true,
            enableOnlineLogoFallback = prefs[Keys.ONLINE_LOGO_FALLBACK] ?: true,
            channelSortMode = ChannelSortMode.entries.firstOrNull {
                it.id == prefs[Keys.CHANNEL_SORT]
            } ?: ChannelSortMode.CHANNEL_NUMBER,
            showChannelNumbers = prefs[Keys.SHOW_CH_NUMBERS] ?: true,
            defaultDecoder = DecoderEngine.entries.firstOrNull {
                it.id == prefs[Keys.DEFAULT_DECODER]
            } ?: DecoderEngine.EXOPLAYER,
            defaultAspectRatio = AspectRatioMode.entries.firstOrNull {
                it.id == prefs[Keys.DEFAULT_ASPECT]
            } ?: AspectRatioMode.FIT,
            defaultAudioChannelMode = AudioChannelMode.entries.firstOrNull {
                it.id == prefs[Keys.DEFAULT_AUDIO_MODE]
            } ?: AudioChannelMode.STEREO,
            preferAudioDescription = prefs[Keys.PREFER_AD] ?: false,
            showTechBadgesInOsd = prefs[Keys.SHOW_TECH_BADGES] ?: true,
            osdTimeoutSeconds = prefs[Keys.OSD_TIMEOUT_SEC] ?: 6,
            recordingStorageMode = RecordingStorageMode.entries.firstOrNull {
                it.id == prefs[Keys.RECORDING_MODE]
            } ?: RecordingStorageMode.INTERNAL,
            internalSafTreeUri = prefs[Keys.INTERNAL_SAF_URI] ?: "",
            externalSafTreeUri = prefs[Keys.EXTERNAL_SAF_URI] ?: "",
            playlistAutoRefreshMinutes = prefs[Keys.PLAYLIST_REFRESH_MIN] ?: 0,
            epgTimeOffsetHours = prefs[Keys.EPG_OFFSET_HOURS] ?: 0,
            epgAutoRefreshHours = prefs[Keys.EPG_REFRESH_HOURS] ?: 12,
            parentalLockEnabled = prefs[Keys.PARENTAL_ENABLED] ?: false,
            parentalPin = prefs[Keys.PARENTAL_PIN] ?: "0000",
            parentalMinAgeRating = prefs[Keys.PARENTAL_MIN_AGE] ?: 17,
            allowInvalidSsl = prefs[Keys.ALLOW_INVALID_SSL] ?: false,
            mediaSessionEnabled = prefs[Keys.MEDIA_SESSION_ENABLED] ?: true,
            remoteMappings = decodeMappings(prefs[Keys.REMOTE_MAPPINGS_JSON])
        )
    }

    private fun encodeMappings(map: Map<String, RemoteButtonMapping>): String {
        val root = JSONObject()
        map.forEach { (slotId, mapping) ->
            val obj = JSONObject().apply {
                put("keyCode", mapping.keyCode)
                put("keyLabel", mapping.keyLabel)
                put("action", mapping.action.id)
            }
            root.put(slotId, obj)
        }
        return root.toString()
    }

    private fun decodeMappings(json: String?): Map<String, RemoteButtonMapping> {
        val defaults = defaultRemoteMappings().toMutableMap()
        if (json.isNullOrBlank()) return defaults
        runCatching {
            val root = JSONObject(json)
            root.keys().forEach { slotId ->
                val obj = root.optJSONObject(slotId) ?: return@forEach
                val keyCode = obj.optInt("keyCode", 0)
                val keyLabel = obj.optString("keyLabel", KeyEvent.keyCodeToString(keyCode).removePrefix("KEYCODE_"))
                val actionId = obj.optString("action", "")
                val action = RemoteAction.entries.firstOrNull { it.id == actionId }
                if (keyCode > 0 && action != null) {
                    defaults[slotId] = RemoteButtonMapping(keyCode, keyLabel, action)
                }
            }
        }
        return defaults
    }
}
