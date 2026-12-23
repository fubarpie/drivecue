package com.example.voice

import android.content.Context
import com.example.data.local.DriveLogDao
import com.example.data.local.DriveLogEntity
import com.example.data.local.PreferencesRepository
import com.example.data.model.BrowseMediaItem
import com.example.data.model.DialoguePhase
import com.example.data.model.DriveCueSettings
import com.example.data.model.DriveSessionState
import com.example.data.model.MediaCategory
import com.example.media.MediaBrowserRepository
import com.example.media.PodcastBrowseMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Stateful multi-turn voice dialogue controller orchestrating:
 * 1) Greeting via selected system TTS engine
 * 2) Category selection (Music / Podcasts / Audiobooks)
 * 3) Live MediaBrowser traversal (Plexamp / AntennaPod / Absorb / any Android Auto media app)
 *    OR explicit Dialogue Test Mode when rehearsing prompts without installed media apps
 * 4) Reading options aloud & listening for ordinal / title voice selection
 * 5) Sending playFromMediaId via MediaControllerCompat & logging session locally in Room
 */
class DriveSessionController(
    private val context: Context,
    private val preferencesRepository: PreferencesRepository,
    private val mediaBrowserRepository: MediaBrowserRepository,
    private val voiceTtsManager: VoiceTtsManager,
    private val driveLogDao: DriveLogDao
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var activeJob: Job? = null

    private val _state = MutableStateFlow(DriveSessionState())
    val state: StateFlow<DriveSessionState> = _state.asStateFlow()

    private var allLoadedItems: List<BrowseMediaItem> = emptyList()
    private var cachedSettings: DriveCueSettings = DriveCueSettings()

    // Explicit rehearsal items shown ONLY when user enables Dialogue Test Mode
    private fun testDialogueItems(category: MediaCategory, mode: PodcastBrowseMode): List<BrowseMediaItem> {
        return when (category) {
            MediaCategory.MUSIC -> listOf(
                BrowseMediaItem("test_m1", "Drive Mix", "Plexamp Station", false, true),
                BrowseMediaItem("test_m2", "Library Radio", "Plexamp Radio", false, true),
                BrowseMediaItem("test_m3", "Evening Synthwave", "Playlist · 42 tracks", false, true),
                BrowseMediaItem("test_m4", "Morning Acoustic", "Playlist · 28 tracks", false, true),
                BrowseMediaItem("test_m5", "Recently Added", "Playlist · 30 tracks", false, true)
            )
            MediaCategory.PODCASTS -> when (mode) {
                PodcastBrowseMode.RESUME_QUEUE -> listOf(
                    BrowseMediaItem("test_p1", "Resume Queue", "24 min remaining", false, true),
                    BrowseMediaItem("test_p2", "Latest Tech Briefing", "18 min left", false, true)
                )
                PodcastBrowseMode.RECENT_EPISODES -> listOf(
                    BrowseMediaItem("test_pe1", "Episode 142: Quiet EVs", "Recent episode · 38m", false, true),
                    BrowseMediaItem("test_pe2", "Weekend History Special", "Recent episode · 52m", false, true),
                    BrowseMediaItem("test_pe3", "Morning News Digest", "Recent episode · 19m", false, true)
                )
                PodcastBrowseMode.SHOWS -> listOf(
                    BrowseMediaItem("test_ps1", "Morning News Digest", "3 new episodes", true, false),
                    BrowseMediaItem("test_ps2", "Engineering Daily", "1 new episode", true, false),
                    BrowseMediaItem("test_ps3", "History Unpacked", "2 new episodes", true, false)
                )
            }
            MediaCategory.AUDIOBOOKS -> listOf(
                BrowseMediaItem("test_b1", "Project Hail Mary", "6h 14m remaining", false, true),
                BrowseMediaItem("test_b2", "The Pragmatic Programmer", "3h 40m remaining", false, true),
                BrowseMediaItem("test_b3", "Dune", "11h 05m remaining", false, true)
            )
        }
    }

    fun startSession(
        triggerDeviceName: String? = null,
        useTestDialogueMode: Boolean = false,
        skipDelay: Boolean = true,
        autoListenMic: Boolean = true
    ) {
        cancelSession()
        activeJob = scope.launch {
            cachedSettings = preferencesRepository.getSettings()
            val label = triggerDeviceName ?: cachedSettings.selectedCarNames.values.firstOrNull()
            _state.value = DriveSessionState(
                isActive = true,
                isTestDialogueMode = useTestDialogueMode,
                triggerDeviceName = label,
                phase = if (!skipDelay && cachedSettings.connectDelaySeconds > 0) {
                    DialoguePhase.WAITING_DELAY
                } else {
                    DialoguePhase.SPEAKING
                },
                statusDetail = if (useTestDialogueMode) "Dialogue Test Mode" else "Live MediaBrowser"
            )

            if (!skipDelay && cachedSettings.connectDelaySeconds > 0) {
                delay(cachedSettings.connectDelaySeconds * 1000L)
            }

            askCategory(autoListenMic)
        }
    }

    private suspend fun askCategory(autoListenMic: Boolean) {
        val devicePrefix = _state.value.triggerDeviceName?.let { "Connected to $it. " } ?: ""
        val prompt = "${devicePrefix}What would you like to listen to? Music, podcasts, or an audiobook?"
        _state.update {
            it.copy(
                phase = DialoguePhase.SPEAKING,
                promptText = prompt,
                selectedCategory = null,
                activeAppName = null,
                currentFolderTitle = null,
                currentOptions = emptyList(),
                pageIndex = 0,
                hasMoreOptions = false,
                errorMessage = null,
                launchedItemTitle = null
            )
        }
        voiceTtsManager.speak(prompt, cachedSettings)
        _state.update { it.copy(phase = DialoguePhase.AWAITING_CATEGORY) }

        if (autoListenMic) {
            listenForCategory()
        }
    }

    fun triggerMicForCurrentPhase() {
        activeJob?.cancel()
        activeJob = scope.launch {
            when (_state.value.phase) {
                DialoguePhase.AWAITING_CATEGORY, DialoguePhase.IDLE, DialoguePhase.ERROR -> listenForCategory()
                DialoguePhase.AWAITING_PODCAST_MODE -> listenForPodcastMode()
                DialoguePhase.AWAITING_ITEM_CHOICE -> listenForItemChoice()
                else -> Unit
            }
        }
    }

    fun repeatCurrentPrompt() {
        activeJob?.cancel()
        activeJob = scope.launch {
            val currentPrompt = _state.value.promptText
            val returnPhase = _state.value.phase
            if (currentPrompt.isBlank()) return@launch
            _state.update { it.copy(phase = DialoguePhase.SPEAKING) }
            voiceTtsManager.speak(currentPrompt, cachedSettings)
            val resumePhase = if (returnPhase == DialoguePhase.SPEAKING || returnPhase == DialoguePhase.LISTENING) {
                DialoguePhase.AWAITING_CATEGORY
            } else returnPhase
            _state.update { it.copy(phase = resumePhase) }
        }
    }

    private suspend fun listenForCategory() {
        _state.update { it.copy(phase = DialoguePhase.LISTENING, statusDetail = "Listening for category...") }
        when (val result = voiceTtsManager.listenOnce(cachedSettings) { partial ->
            _state.update { it.copy(lastHeardText = partial) }
        }) {
            is ListenResult.Heard -> {
                _state.update { it.copy(lastHeardText = result.candidates.firstOrNull().orEmpty()) }
                when (val cmd = VoiceCommandParser.parseCategory(result.candidates)) {
                    is ParsedCommand.PickCategory -> handleCategoryChosen(cmd.category, autoListenMic = true)
                    is ParsedCommand.ResumeCurrent -> handleQuickResume()
                    is ParsedCommand.Repeat -> {
                        voiceTtsManager.speak(_state.value.promptText, cachedSettings)
                        _state.update { it.copy(phase = DialoguePhase.AWAITING_CATEGORY) }
                    }
                    is ParsedCommand.Cancel -> finishCancelled()
                    else -> {
                        val retry = "Please say music, podcasts, or audiobooks — or tap an option below."
                        _state.update { it.copy(phase = DialoguePhase.SPEAKING, promptText = retry) }
                        voiceTtsManager.speak(retry, cachedSettings)
                        _state.update { it.copy(phase = DialoguePhase.AWAITING_CATEGORY) }
                    }
                }
            }
            is ListenResult.Error -> {
                _state.update {
                    it.copy(
                        phase = DialoguePhase.AWAITING_CATEGORY,
                        statusDetail = result.message
                    )
                }
            }
        }
    }

    fun selectCategory(category: MediaCategory) {
        activeJob?.cancel()
        activeJob = scope.launch {
            cachedSettings = preferencesRepository.getSettings()
            handleCategoryChosen(category, autoListenMic = true)
        }
    }

    private suspend fun handleCategoryChosen(category: MediaCategory, autoListenMic: Boolean) {
        val slot = cachedSettings.slotFor(category)
        if (category == MediaCategory.PODCASTS) {
            val prompt = "For ${slot.appLabel}, would you like to resume your queue, hear recent episodes, or pick a show?"
            _state.update {
                it.copy(
                    selectedCategory = category,
                    activeAppName = slot.appLabel,
                    phase = DialoguePhase.SPEAKING,
                    promptText = prompt,
                    currentOptions = emptyList(),
                    errorMessage = null
                )
            }
            voiceTtsManager.speak(prompt, cachedSettings)
            _state.update { it.copy(phase = DialoguePhase.AWAITING_PODCAST_MODE) }
            if (autoListenMic) listenForPodcastMode()
            return
        }

        browseAndReadCategory(category, PodcastBrowseMode.RECENT_EPISODES, autoListenMic)
    }

    private suspend fun listenForPodcastMode() {
        _state.update { it.copy(phase = DialoguePhase.LISTENING, statusDetail = "Listening: resume, recent, or shows") }
        when (val result = voiceTtsManager.listenOnce(cachedSettings) { partial ->
            _state.update { it.copy(lastHeardText = partial) }
        }) {
            is ListenResult.Heard -> {
                _state.update { it.copy(lastHeardText = result.candidates.firstOrNull().orEmpty()) }
                when (val cmd = VoiceCommandParser.parsePodcastMode(result.candidates)) {
                    is ParsedCommand.PickPodcastMode -> browseAndReadCategory(
                        MediaCategory.PODCASTS,
                        cmd.mode,
                        autoListenMic = true
                    )
                    is ParsedCommand.GoBack -> askCategory(autoListenMic = true)
                    is ParsedCommand.Cancel -> finishCancelled()
                    is ParsedCommand.Repeat -> {
                        voiceTtsManager.speak(_state.value.promptText, cachedSettings)
                        _state.update { it.copy(phase = DialoguePhase.AWAITING_PODCAST_MODE) }
                    }
                    else -> _state.update {
                        it.copy(
                            phase = DialoguePhase.AWAITING_PODCAST_MODE,
                            statusDetail = "Tap Resume Queue, Recent Episodes, or Shows."
                        )
                    }
                }
            }
            is ListenResult.Error -> {
                _state.update {
                    it.copy(
                        phase = DialoguePhase.AWAITING_PODCAST_MODE,
                        statusDetail = result.message
                    )
                }
            }
        }
    }

    fun selectPodcastMode(mode: PodcastBrowseMode) {
        activeJob?.cancel()
        activeJob = scope.launch {
            cachedSettings = preferencesRepository.getSettings()
            browseAndReadCategory(MediaCategory.PODCASTS, mode, autoListenMic = true)
        }
    }

    private suspend fun browseAndReadCategory(
        category: MediaCategory,
        podcastMode: PodcastBrowseMode,
        autoListenMic: Boolean
    ) {
        val slot = cachedSettings.slotFor(category)
        _state.update {
            it.copy(
                selectedCategory = category,
                activeAppName = slot.appLabel,
                phase = DialoguePhase.BROWSING_APP,
                statusDetail = if (it.isTestDialogueMode) "Loading test prompts..." else "Browsing ${slot.appLabel}...",
                errorMessage = null
            )
        }

        if (_state.value.isTestDialogueMode) {
            allLoadedItems = testDialogueItems(category, podcastMode)
            val folderLabel = when (category) {
                MediaCategory.MUSIC -> "Plexamp Playlists & Radios"
                MediaCategory.PODCASTS -> when (podcastMode) {
                    PodcastBrowseMode.RESUME_QUEUE -> "Resume Queue"
                    PodcastBrowseMode.RECENT_EPISODES -> "Recent Episodes"
                    PodcastBrowseMode.SHOWS -> "Your Shows"
                }
                MediaCategory.AUDIOBOOKS -> "Currently Listening"
            }
            readPage(folderLabel, pageIndex = 0, autoListenMic = autoListenMic)
            return
        }

        val browseResult = mediaBrowserRepository.loadSmartOptionsForCategory(slot, podcastMode)
        browseResult.onSuccess { smart ->
            if (smart.items.isEmpty()) {
                val msg = "${slot.appLabel} returned no browsable items. You can pin a folder in the Apps tab or resume directly."
                _state.update {
                    it.copy(
                        phase = DialoguePhase.AWAITING_ITEM_CHOICE,
                        promptText = msg,
                        errorMessage = msg,
                        currentOptions = emptyList()
                    )
                }
                voiceTtsManager.speak(msg, cachedSettings)
                return
            }
            allLoadedItems = smart.items
            readPage(smart.folderTitle, pageIndex = 0, autoListenMic = autoListenMic)
        }.onFailure { err ->
            val msg = err.message ?: "Couldn't browse ${slot.appLabel}."
            _state.update {
                it.copy(
                    phase = DialoguePhase.ERROR,
                    promptText = msg,
                    errorMessage = msg,
                    statusDetail = "Check app connection in Apps tab"
                )
            }
            voiceTtsManager.speak("I couldn't connect to ${slot.appLabel}. Check the Apps tab to configure it.", cachedSettings)
        }
    }

    private suspend fun readPage(folderTitle: String, pageIndex: Int, autoListenMic: Boolean) {
        val pageSize = cachedSettings.maxSpokenItems
        val start = pageIndex * pageSize
        val slice = allLoadedItems.drop(start).take(pageSize)
        val hasMore = start + pageSize < allLoadedItems.size

        val spokenList = slice.mapIndexed { idx, item ->
            val number = idx + 1
            val sub = item.subtitle?.takeIf { it.isNotBlank() && it.length < 35 }?.let { " — $it" } ?: ""
            "$number, ${item.title}$sub"
        }.joinToString(". ")

        val moreHint = if (hasMore) " Or say more for additional options." else ""
        val prompt = "From $folderTitle: $spokenList. Which number would you like?$moreHint"

        _state.update {
            it.copy(
                phase = DialoguePhase.SPEAKING,
                currentFolderTitle = folderTitle,
                currentOptions = slice,
                pageIndex = pageIndex,
                hasMoreOptions = hasMore,
                promptText = prompt
            )
        }
        voiceTtsManager.speak(prompt, cachedSettings)
        _state.update { it.copy(phase = DialoguePhase.AWAITING_ITEM_CHOICE) }

        if (autoListenMic) {
            listenForItemChoice()
        }
    }

    fun showMoreOptions() {
        activeJob?.cancel()
        activeJob = scope.launch {
            val nextPage = _state.value.pageIndex + 1
            if (nextPage * cachedSettings.maxSpokenItems < allLoadedItems.size) {
                readPage(_state.value.currentFolderTitle ?: "Options", nextPage, autoListenMic = true)
            }
        }
    }

    private suspend fun listenForItemChoice() {
        _state.update { it.copy(phase = DialoguePhase.LISTENING, statusDetail = "Listening for your choice...") }
        val options = _state.value.currentOptions
        when (val result = voiceTtsManager.listenOnce(cachedSettings) { partial ->
            _state.update { it.copy(lastHeardText = partial) }
        }) {
            is ListenResult.Heard -> {
                _state.update { it.copy(lastHeardText = result.candidates.firstOrNull().orEmpty()) }
                when (val cmd = VoiceCommandParser.parseOption(result.candidates, options)) {
                    is ParsedCommand.PickOption -> selectItem(options[cmd.index])
                    is ParsedCommand.MoreOptions -> {
                        if (_state.value.hasMoreOptions) showMoreOptions()
                        else _state.update { it.copy(phase = DialoguePhase.AWAITING_ITEM_CHOICE, statusDetail = "No more items.") }
                    }
                    is ParsedCommand.Repeat -> {
                        voiceTtsManager.speak(_state.value.promptText, cachedSettings)
                        _state.update { it.copy(phase = DialoguePhase.AWAITING_ITEM_CHOICE) }
                    }
                    is ParsedCommand.GoBack -> askCategory(autoListenMic = true)
                    is ParsedCommand.ResumeCurrent -> handleQuickResume()
                    is ParsedCommand.Cancel -> finishCancelled()
                    else -> _state.update {
                        it.copy(
                            phase = DialoguePhase.AWAITING_ITEM_CHOICE,
                            statusDetail = "Tap an item or say a number (1–${options.size})."
                        )
                    }
                }
            }
            is ListenResult.Error -> {
                _state.update {
                    it.copy(
                        phase = DialoguePhase.AWAITING_ITEM_CHOICE,
                        statusDetail = result.message
                    )
                }
            }
        }
    }

    fun selectItem(item: BrowseMediaItem) {
        activeJob?.cancel()
        activeJob = scope.launch {
            val category = _state.value.selectedCategory ?: MediaCategory.MUSIC
            val slot = cachedSettings.slotFor(category)

            // If item is a browsable container (like a Podcast show in AntennaPod), drill into episodes!
            if (item.isBrowsable && !item.isPlayable) {
                if (_state.value.isTestDialogueMode) {
                    allLoadedItems = listOf(
                        BrowseMediaItem("test_ep1", "Latest from ${item.title}", "32 min", false, true),
                        BrowseMediaItem("test_ep2", "Previous Episode", "41 min", false, true)
                    )
                    readPage(item.title, pageIndex = 0, autoListenMic = true)
                    return@launch
                }

                _state.update {
                    it.copy(phase = DialoguePhase.BROWSING_APP, statusDetail = "Loading ${item.title}...")
                }
                val children = mediaBrowserRepository.browseChildren(
                    slot.packageName,
                    slot.serviceClassName,
                    item.mediaId
                )
                children.onSuccess { list ->
                    allLoadedItems = list
                    readPage(item.title, pageIndex = 0, autoListenMic = true)
                }.onFailure { err ->
                    _state.update {
                        it.copy(
                            phase = DialoguePhase.ERROR,
                            errorMessage = err.message ?: "Failed loading ${item.title}"
                        )
                    }
                }
                return@launch
            }

            // Otherwise play the chosen item!
            _state.update {
                it.copy(
                    phase = DialoguePhase.STARTING_PLAYBACK,
                    statusDetail = if (it.isTestDialogueMode) "Test selection complete" else "Starting ${item.title}..."
                )
            }

            val announcement = if (_state.value.isTestDialogueMode) {
                "Test mode: would now play ${item.title} on ${slot.appLabel}. Have a safe drive."
            } else {
                "Starting ${item.title} on ${slot.appLabel}. Have a safe drive."
            }

            val success = if (_state.value.isTestDialogueMode) {
                true
            } else {
                mediaBrowserRepository.playMediaItem(slot.packageName, slot.serviceClassName, item.mediaId).isSuccess
            }

            voiceTtsManager.speak(announcement, cachedSettings)

            driveLogDao.insertLog(
                DriveLogEntity(
                    timestampMs = System.currentTimeMillis(),
                    triggerSource = _state.value.triggerDeviceName ?: "Manual Cockpit",
                    categoryName = category.displayName,
                    appLabel = slot.appLabel,
                    chosenTitle = item.title,
                    wasSuccessful = success,
                    isTestMode = _state.value.isTestDialogueMode
                )
            )

            _state.update {
                it.copy(
                    phase = if (success) DialoguePhase.DONE else DialoguePhase.ERROR,
                    promptText = announcement,
                    launchedItemTitle = item.title,
                    errorMessage = if (success) null else "Could not start playback in ${slot.appLabel}."
                )
            }
        }
    }

    private suspend fun handleQuickResume() {
        val category = _state.value.selectedCategory ?: MediaCategory.PODCASTS
        val slot = cachedSettings.slotFor(category)
        val ok = if (_state.value.isTestDialogueMode) {
            true
        } else {
            mediaBrowserRepository.resumePlayback(slot.packageName, slot.serviceClassName).isSuccess
        }
        val msg = if (ok) "Resuming ${slot.appLabel}. Have a safe drive." else "Couldn't resume ${slot.appLabel}."
        voiceTtsManager.speak(msg, cachedSettings)
        _state.update {
            it.copy(
                phase = if (ok) DialoguePhase.DONE else DialoguePhase.ERROR,
                promptText = msg,
                launchedItemTitle = "Resumed playback"
            )
        }
    }

    fun goBackToCategories() {
        activeJob?.cancel()
        activeJob = scope.launch { askCategory(autoListenMic = false) }
    }

    private suspend fun finishCancelled() {
        voiceTtsManager.speak("Okay, enjoy your drive.", cachedSettings)
        cancelSession()
    }

    fun cancelSession() {
        activeJob?.cancel()
        activeJob = null
        voiceTtsManager.stopAll()
        _state.value = DriveSessionState(isActive = false, phase = DialoguePhase.IDLE)
    }

    fun toggleTestDialogueMode(enabled: Boolean) {
        _state.update { it.copy(isTestDialogueMode = enabled) }
    }

    fun testVoiceGreeting() {
        activeJob?.cancel()
        activeJob = scope.launch {
            val settings = preferencesRepository.getSettings()
            val sampleCar = settings.selectedCarNames.values.firstOrNull() ?: "your car"
            voiceTtsManager.speak(
                "Connected to $sampleCar. What would you like to listen to? Music, podcasts, or an audiobook?",
                settings
            )
        }
    }
}
