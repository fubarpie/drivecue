package com.example.data.model

/**
 * The three primary spoken drive media categories supported by DriveCue.
 */
enum class MediaCategory(
    val displayName: String,
    val spokenLabel: String,
    val presetPackage: String,
    val presetAppName: String,
    val fallbackPackage: String? = null,
    val presetHints: String
) {
    MUSIC(
        displayName = "Music",
        spokenLabel = "music",
        presetPackage = "tv.plex.labs.plexamp",
        presetAppName = "Plexamp",
        presetHints = "Smart picks from playlists, radios, mixes, and history"
    ),
    PODCASTS(
        displayName = "Podcasts",
        spokenLabel = "podcasts",
        presetPackage = "de.danoeh.antennapod",
        presetAppName = "AntennaPod",
        presetHints = "Resume queue, recent episodes, and show subscriptions"
    ),
    AUDIOBOOKS(
        displayName = "Audiobooks",
        spokenLabel = "audiobooks",
        presetPackage = "com.barnabas.absorb",
        presetAppName = "Absorb",
        fallbackPackage = "com.audiobookshelf.app",
        presetHints = "Currently listening and in-progress audiobooks"
    )
}

/**
 * Represents a real Android Auto-compatible MediaBrowserService app discovered on the device.
 */
data class DiscoveredMediaApp(
    val packageName: String,
    val serviceClassName: String,
    val label: String,
    val isInstalled: Boolean,
    val isPresetFor: MediaCategory? = null,
    val supportsMedia3: Boolean = false
)

/**
 * A single browsable or playable item returned from an external MediaBrowserService.
 */
data class BrowseMediaItem(
    val mediaId: String,
    val title: String,
    val subtitle: String? = null,
    val isBrowsable: Boolean,
    val isPlayable: Boolean,
    val parentId: String? = null,
    val isRemembered: Boolean = false,
    val suggestionReason: String? = null
)

/**
 * Configuration assigned to one of the three media categories.
 */
data class CategorySlotConfig(
    val category: MediaCategory,
    val packageName: String,
    val serviceClassName: String = "",
    val appLabel: String = category.presetAppName,
    val primaryFolderId: String? = null,
    val primaryFolderTitle: String? = null,
    val secondaryFolderId: String? = null,
    val secondaryFolderTitle: String? = null
)

/**
 * A real paired Bluetooth device retrieved via BluetoothAdapter.bondedDevices.
 */
data class PairedBluetoothDevice(
    val name: String,
    val address: String,
    val isLikelyCarAudio: Boolean,
    val isSelectedTrigger: Boolean,
    val alias: String? = null
) {
    val effectiveName: String
        get() = alias?.trim()?.takeIf { it.isNotEmpty() } ?: name
}

/**
 * An installed system Text-to-Speech engine from TextToSpeech.getEngines().
 */
data class TtsEngineInfo(
    val packageName: String,
    val label: String
)

/**
 * All locally stored user preferences for DriveCue.
 */
data class DriveCueSettings(
    val autoTriggerEnabled: Boolean = true,
    val selectedCarAddresses: Set<String> = emptySet(),
    val selectedCarNames: Map<String, String> = emptyMap(),
    val carDeviceAliases: Map<String, String> = emptyMap(),
    val connectDelaySeconds: Int = 3,
    val cooldownMinutes: Int = 5,
    val autoOpenScreenOnTrigger: Boolean = true,
    val ttsEnginePackage: String = "",
    val ttsSpeechRate: Float = 1.0f,
    val ttsPitch: Float = 1.0f,
    val duckAudioDuringSpeech: Boolean = true,
    val maxSpokenItems: Int = 4,
    val listenTimeoutSeconds: Int = 8,
    val forceDarkCockpit: Boolean = false,
    val useDynamicColor: Boolean = true,
    val showTestingTools: Boolean = false,
    val openMediaAppAfterChoice: Boolean = false,
    val preferOfflineSpeech: Boolean = true,
    val musicSlot: CategorySlotConfig = CategorySlotConfig(
        category = MediaCategory.MUSIC,
        packageName = MediaCategory.MUSIC.presetPackage,
        appLabel = MediaCategory.MUSIC.presetAppName
    ),
    val podcastSlot: CategorySlotConfig = CategorySlotConfig(
        category = MediaCategory.PODCASTS,
        packageName = MediaCategory.PODCASTS.presetPackage,
        appLabel = MediaCategory.PODCASTS.presetAppName
    ),
    val audiobookSlot: CategorySlotConfig = CategorySlotConfig(
        category = MediaCategory.AUDIOBOOKS,
        packageName = MediaCategory.AUDIOBOOKS.presetPackage,
        appLabel = MediaCategory.AUDIOBOOKS.presetAppName
    ),
    val lastTriggerTimestampMs: Long = 0L
) {
    fun slotFor(category: MediaCategory): CategorySlotConfig = when (category) {
        MediaCategory.MUSIC -> musicSlot
        MediaCategory.PODCASTS -> podcastSlot
        MediaCategory.AUDIOBOOKS -> audiobookSlot
    }

    fun displayNameFor(address: String, fallback: String): String {
        val alias = carDeviceAliases[address]?.trim()
        if (!alias.isNullOrEmpty()) return alias
        val savedName = selectedCarNames[address]?.trim()
        if (!savedName.isNullOrEmpty()) return savedName
        return fallback
    }

    fun primaryCarDisplayName(): String? {
        val firstAddr = selectedCarAddresses.firstOrNull() ?: return null
        return displayNameFor(firstAddr, selectedCarNames[firstAddr] ?: "your car")
    }
}

/**
 * Voice dialogue state machine phases during an active drive prompt.
 */
enum class DialoguePhase {
    IDLE,
    WAITING_DELAY,
    SPEAKING,
    LISTENING,
    BROWSING_APP,
    AWAITING_CATEGORY,
    AWAITING_PODCAST_MODE,
    AWAITING_ITEM_CHOICE,
    STARTING_PLAYBACK,
    DONE,
    ERROR
}

/**
 * Live state exposed by the DriveSessionController to DriveScreen.
 */
data class DriveSessionState(
    val isActive: Boolean = false,
    val isTestDialogueMode: Boolean = false,
    val triggerDeviceName: String? = null,
    val phase: DialoguePhase = DialoguePhase.IDLE,
    val promptText: String = "",
    val lastHeardText: String = "",
    val statusDetail: String = "",
    val selectedCategory: MediaCategory? = null,
    val activeAppName: String? = null,
    val activeAppPackage: String? = null,
    val currentFolderTitle: String? = null,
    val currentOptions: List<BrowseMediaItem> = emptyList(),
    val pageIndex: Int = 0,
    val hasMoreOptions: Boolean = false,
    val errorMessage: String? = null,
    val launchedItemTitle: String? = null
)

/**
 * Live state mirrored from the selected external media app's MediaSession for in-app controls.
 */
data class ActivePlaybackState(
    val isConnected: Boolean = false,
    val packageName: String = "",
    val serviceClassName: String = "",
    val appLabel: String = "",
    val category: MediaCategory = MediaCategory.MUSIC,
    val title: String = "",
    val subtitle: String = "",
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L
)
