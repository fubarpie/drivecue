package com.example.data.local

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.CategorySlotConfig
import com.example.data.model.DriveCueSettings
import com.example.data.model.MediaCategory
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.driveCueDataStore by preferencesDataStore(name = "drivecue_prefs")

class PreferencesRepository(private val context: Context) {

    private object Keys {
        val AUTO_TRIGGER = booleanPreferencesKey("auto_trigger_enabled")
        val CAR_ADDRESSES = stringSetPreferencesKey("car_addresses")
        val CAR_NAME_ENTRIES = stringSetPreferencesKey("car_name_entries")
        val CAR_ALIAS_ENTRIES = stringSetPreferencesKey("car_alias_entries")
        val CONNECT_DELAY = intPreferencesKey("connect_delay_sec")
        val COOLDOWN_MIN = intPreferencesKey("cooldown_min")
        val AUTO_OPEN_SCREEN = booleanPreferencesKey("auto_open_screen")
        val TTS_ENGINE = stringPreferencesKey("tts_engine_pkg")
        val TTS_RATE = floatPreferencesKey("tts_rate")
        val TTS_PITCH = floatPreferencesKey("tts_pitch")
        val DUCK_AUDIO = booleanPreferencesKey("duck_audio")
        val MAX_ITEMS = intPreferencesKey("max_spoken_items")
        val LISTEN_TIMEOUT = intPreferencesKey("listen_timeout_sec")
        val FORCE_DARK = booleanPreferencesKey("force_dark_cockpit")
        val USE_DYNAMIC_COLOR = booleanPreferencesKey("use_dynamic_color")
        val SHOW_TESTING_TOOLS = booleanPreferencesKey("show_testing_tools")
        val OPEN_MEDIA_APP = booleanPreferencesKey("open_media_app_after_choice")
        val PREFER_OFFLINE = booleanPreferencesKey("prefer_offline_speech")
        val LAST_TRIGGER_MS = longPreferencesKey("last_trigger_ms")

        fun slotPkg(cat: MediaCategory) = stringPreferencesKey("slot_pkg_${cat.name}")
        fun slotSvc(cat: MediaCategory) = stringPreferencesKey("slot_svc_${cat.name}")
        fun slotLabel(cat: MediaCategory) = stringPreferencesKey("slot_label_${cat.name}")
        fun slotPrimaryId(cat: MediaCategory) = stringPreferencesKey("slot_p_id_${cat.name}")
        fun slotPrimaryTitle(cat: MediaCategory) = stringPreferencesKey("slot_p_title_${cat.name}")
        fun slotSecondaryId(cat: MediaCategory) = stringPreferencesKey("slot_s_id_${cat.name}")
        fun slotSecondaryTitle(cat: MediaCategory) = stringPreferencesKey("slot_s_title_${cat.name}")
    }

    val settingsFlow: Flow<DriveCueSettings> = context.driveCueDataStore.data.map { prefs ->
        mapPreferences(prefs)
    }

    suspend fun getSettings(): DriveCueSettings = settingsFlow.first()

    private fun parseMap(raw: Set<String>?): Map<String, String> = buildMap {
        raw?.forEach { entry ->
            val idx = entry.indexOf('|')
            if (idx > 0) {
                put(entry.substring(0, idx), entry.substring(idx + 1))
            }
        }
    }

    private fun mapPreferences(prefs: Preferences): DriveCueSettings {
        return DriveCueSettings(
            autoTriggerEnabled = prefs[Keys.AUTO_TRIGGER] ?: true,
            selectedCarAddresses = prefs[Keys.CAR_ADDRESSES] ?: emptySet(),
            selectedCarNames = parseMap(prefs[Keys.CAR_NAME_ENTRIES]),
            carDeviceAliases = parseMap(prefs[Keys.CAR_ALIAS_ENTRIES]),
            connectDelaySeconds = (prefs[Keys.CONNECT_DELAY] ?: 3).coerceIn(0, 10),
            cooldownMinutes = (prefs[Keys.COOLDOWN_MIN] ?: 5).coerceIn(1, 60),
            autoOpenScreenOnTrigger = prefs[Keys.AUTO_OPEN_SCREEN] ?: true,
            ttsEnginePackage = prefs[Keys.TTS_ENGINE] ?: "",
            ttsSpeechRate = (prefs[Keys.TTS_RATE] ?: 1.0f).coerceIn(0.75f, 1.5f),
            ttsPitch = (prefs[Keys.TTS_PITCH] ?: 1.0f).coerceIn(0.75f, 1.4f),
            duckAudioDuringSpeech = prefs[Keys.DUCK_AUDIO] ?: true,
            maxSpokenItems = (prefs[Keys.MAX_ITEMS] ?: 4).coerceIn(2, 6),
            listenTimeoutSeconds = (prefs[Keys.LISTEN_TIMEOUT] ?: 8).coerceIn(5, 15),
            forceDarkCockpit = prefs[Keys.FORCE_DARK] ?: false,
            useDynamicColor = prefs[Keys.USE_DYNAMIC_COLOR] ?: true,
            showTestingTools = prefs[Keys.SHOW_TESTING_TOOLS] ?: false,
            openMediaAppAfterChoice = prefs[Keys.OPEN_MEDIA_APP] ?: false,
            preferOfflineSpeech = prefs[Keys.PREFER_OFFLINE] ?: true,
            musicSlot = readSlot(prefs, MediaCategory.MUSIC),
            podcastSlot = readSlot(prefs, MediaCategory.PODCASTS),
            audiobookSlot = readSlot(prefs, MediaCategory.AUDIOBOOKS),
            lastTriggerTimestampMs = prefs[Keys.LAST_TRIGGER_MS] ?: 0L
        )
    }

    private fun readSlot(prefs: Preferences, category: MediaCategory): CategorySlotConfig {
        return CategorySlotConfig(
            category = category,
            packageName = prefs[Keys.slotPkg(category)] ?: category.presetPackage,
            serviceClassName = prefs[Keys.slotSvc(category)] ?: "",
            appLabel = prefs[Keys.slotLabel(category)] ?: category.presetAppName,
            primaryFolderId = prefs[Keys.slotPrimaryId(category)],
            primaryFolderTitle = prefs[Keys.slotPrimaryTitle(category)],
            secondaryFolderId = prefs[Keys.slotSecondaryId(category)],
            secondaryFolderTitle = prefs[Keys.slotSecondaryTitle(category)]
        )
    }

    suspend fun setAutoTriggerEnabled(enabled: Boolean) {
        context.driveCueDataStore.edit { it[Keys.AUTO_TRIGGER] = enabled }
    }

    suspend fun toggleCarDevice(address: String, name: String) {
        context.driveCueDataStore.edit { prefs ->
            val current = (prefs[Keys.CAR_ADDRESSES] ?: emptySet()).toMutableSet()
            val names = (prefs[Keys.CAR_NAME_ENTRIES] ?: emptySet())
                .filterNot { it.startsWith("$address|") }
                .toMutableSet()
            if (current.contains(address)) {
                current.remove(address)
            } else {
                current.add(address)
                names.add("$address|$name")
            }
            prefs[Keys.CAR_ADDRESSES] = current
            prefs[Keys.CAR_NAME_ENTRIES] = names
        }
    }

    suspend fun setCarDeviceAlias(address: String, alias: String) {
        context.driveCueDataStore.edit { prefs ->
            val cleaned = alias.replace("|", " ").trim()
            val aliases = (prefs[Keys.CAR_ALIAS_ENTRIES] ?: emptySet())
                .filterNot { it.startsWith("$address|") }
                .toMutableSet()
            if (cleaned.isNotEmpty()) {
                aliases.add("$address|$cleaned")
            }
            prefs[Keys.CAR_ALIAS_ENTRIES] = aliases
        }
    }

    suspend fun setConnectDelaySeconds(seconds: Int) {
        context.driveCueDataStore.edit { it[Keys.CONNECT_DELAY] = seconds.coerceIn(0, 10) }
    }

    suspend fun setCooldownMinutes(minutes: Int) {
        context.driveCueDataStore.edit { it[Keys.COOLDOWN_MIN] = minutes.coerceIn(1, 60) }
    }

    suspend fun setAutoOpenScreenOnTrigger(enabled: Boolean) {
        context.driveCueDataStore.edit { it[Keys.AUTO_OPEN_SCREEN] = enabled }
    }

    suspend fun setTtsEngine(packageName: String) {
        context.driveCueDataStore.edit { it[Keys.TTS_ENGINE] = packageName }
    }

    suspend fun setTtsSpeechRate(rate: Float) {
        context.driveCueDataStore.edit { it[Keys.TTS_RATE] = rate.coerceIn(0.75f, 1.5f) }
    }

    suspend fun setTtsPitch(pitch: Float) {
        context.driveCueDataStore.edit { it[Keys.TTS_PITCH] = pitch.coerceIn(0.75f, 1.4f) }
    }

    suspend fun setDuckAudio(enabled: Boolean) {
        context.driveCueDataStore.edit { it[Keys.DUCK_AUDIO] = enabled }
    }

    suspend fun setMaxSpokenItems(count: Int) {
        context.driveCueDataStore.edit { it[Keys.MAX_ITEMS] = count.coerceIn(2, 6) }
    }

    suspend fun setPreferOfflineSpeech(enabled: Boolean) {
        context.driveCueDataStore.edit { it[Keys.PREFER_OFFLINE] = enabled }
    }

    suspend fun setForceDarkCockpit(enabled: Boolean) {
        context.driveCueDataStore.edit { it[Keys.FORCE_DARK] = enabled }
    }

    suspend fun setUseDynamicColor(enabled: Boolean) {
        context.driveCueDataStore.edit { it[Keys.USE_DYNAMIC_COLOR] = enabled }
    }

    suspend fun setShowTestingTools(enabled: Boolean) {
        context.driveCueDataStore.edit { it[Keys.SHOW_TESTING_TOOLS] = enabled }
    }

    suspend fun setOpenMediaAppAfterChoice(enabled: Boolean) {
        context.driveCueDataStore.edit { it[Keys.OPEN_MEDIA_APP] = enabled }
    }

    suspend fun saveCategorySlot(slot: CategorySlotConfig) {
        context.driveCueDataStore.edit { prefs ->
            prefs[Keys.slotPkg(slot.category)] = slot.packageName
            prefs[Keys.slotSvc(slot.category)] = slot.serviceClassName
            prefs[Keys.slotLabel(slot.category)] = slot.appLabel
            if (slot.primaryFolderId != null) {
                prefs[Keys.slotPrimaryId(slot.category)] = slot.primaryFolderId
                prefs[Keys.slotPrimaryTitle(slot.category)] = slot.primaryFolderTitle ?: ""
            } else {
                prefs.remove(Keys.slotPrimaryId(slot.category))
                prefs.remove(Keys.slotPrimaryTitle(slot.category))
            }
            if (slot.secondaryFolderId != null) {
                prefs[Keys.slotSecondaryId(slot.category)] = slot.secondaryFolderId
                prefs[Keys.slotSecondaryTitle(slot.category)] = slot.secondaryFolderTitle ?: ""
            } else {
                prefs.remove(Keys.slotSecondaryId(slot.category))
                prefs.remove(Keys.slotSecondaryTitle(slot.category))
            }
        }
    }

    suspend fun recordTriggerTimestamp(timestampMs: Long) {
        context.driveCueDataStore.edit { it[Keys.LAST_TRIGGER_MS] = timestampMs }
    }
}
