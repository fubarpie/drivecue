package com.example.voice

import android.content.Context
import com.example.data.local.DriveLogDao
import com.example.data.local.DriveLogEntity
import com.example.data.local.MediaHistoryDao
import com.example.data.local.MediaHistoryEntity
import com.example.data.local.PreferencesRepository
import com.example.data.model.BrowseMediaItem
import com.example.data.model.DialoguePhase
import com.example.data.model.DriveCueSettings
import com.example.data.model.DriveSessionState
import com.example.data.model.MediaCategory
import com.example.media.MediaBrowserRepository
import com.example.media.MediaPlaybackController
import com.example.media.PodcastBrowseMode
import kotlinx.coroutines.CancellationException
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
 * Stateful multi-turn voice dialogue controller with:
 * - Session-scoped exclusive audio focus so existing media pauses throughout selection
 * - Natural, concise driver-friendly TTS phrasing
 * - Custom Bluetooth device alias announcements
 * - Conversational NLU (filler stripping, intent scoring, direct remembered shortcuts)
 * - Smart Plexamp/Absorb playable suggestions ranked with local Room history
 * - Reliable AntennaPod show->episode drill-down, playback confirmation & live transport controls
 */
class DriveSessionController(
    private val context: Context,
    private val preferencesRepository: PreferencesRepository,
    private val mediaBrowserRepository: MediaBrowserRepository,
    private val mediaPlaybackController: MediaPlaybackController,
    private val voiceTtsManager: VoiceTtsManager,
    private val driveLogDao: DriveLogDao,
    private val mediaHistoryDao: MediaHistoryDao
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var activeJob: Job? = null

    private val _state = MutableStateFlow(DriveSessionState())
    val state: StateFlow<DriveSessionState> = _state.asStateFlow()

    private var allLoadedItems: List<BrowseMediaItem> = emptyList()
    private var cachedSettings: DriveCueSettings = DriveCueSettings()

    private fun testDialogueItems(category: MediaCategory, mode: PodcastBrowseMode): List<BrowseMediaItem> {
        return when (category) {
            MediaCategory.MUSIC -> listOf(
                BrowseMediaItem("test_m1", "Drive Mix", "Frequent pick", false, true, isRemembered = true, suggestionReason = "Frequent pick"),
                BrowseMediaItem("test_m2", "Library Radio", "Plexamp Station", false, true, suggestionReason = "Station"),
                BrowseMediaItem("test_m3", "Evening Synthwave", "Playlist · 42 tracks", false, true, suggestionReason = "Playlist"),
                BrowseMediaItem("test_m4", "Morning Acoustic", "Playlist · 28 tracks", false, true, suggestionReason = "Playlist"),
                BrowseMediaItem("test_m5", "Recently Added", "Playlist · 30 tracks", false, true, suggestionReason = "Recent")
            )
            MediaCategory.PODCASTS -> when (mode) {
                PodcastBrowseMode.RESUME_QUEUE -> listOf(
                    BrowseMediaItem("test_p1", "Tech Briefing", "24 min left", false, true),
                    BrowseMediaItem("test_p2", "Morning News Digest", "18 min left", false, true)
                )
                PodcastBrowseMode.RECENT_EPISODES -> listOf(
                    BrowseMediaItem("test_pe1", "Episode 142: Quiet EVs", "38m", false, true),
                    BrowseMediaItem("test_pe2", "Weekend History Special", "52m", false, true),
                    BrowseMediaItem("test_pe3", "Morning News Digest", "19m", false, true)
                )
                PodcastBrowseMode.SHOWS -> listOf(
                    BrowseMediaItem("test_ps1", "Morning News Digest", "3 new episodes", true, false),
                    BrowseMediaItem("test_ps2", "Engineering Daily", "1 new episode", true, false),
                    BrowseMediaItem("test_ps3", "History Unpacked", "2 new episodes", true, false)
                )
            }
            MediaCategory.AUDIOBOOKS -> listOf(
                BrowseMediaItem("test_b1", "Project Hail Mary", "6h 14m left", false, true, isRemembered = true, suggestionReason = "Played recently"),
                BrowseMediaItem("test_b2", "The Pragmatic Programmer", "3h 40m left", false, true),
                BrowseMediaItem("test_b3", "Dune", "11h 05m left", false, true)
            )
        }
    }

    private fun launchSafe(block: suspend () -> Unit): Job = scope.launch {
        try {
            block()
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            runCatching { voiceTtsManager.releaseSessionAudioHold() }
            val msg = t.message?.takeIf { it.isNotBlank() }
                ?: "Something went wrong starting the voice prompt."
            _state.update {
                it.copy(
                    isActive = false,
                    phase = DialoguePhase.ERROR,
                    promptText = msg,
                    errorMessage = msg,
                    statusDetail = "Tap Try Again or use a button below"
                )
            }
        }
    }

    fun startSession(
        triggerDeviceName: String? = null,
        useTestDialogueMode: Boolean = false,
        skipDelay: Boolean = true,
        autoListenMic: Boolean = true
    ) {
        cancelSession()
        activeJob = launchSafe {
            runSessionInternal(triggerDeviceName, useTestDialogueMode, skipDelay, autoListenMic)
        }
    }

    /**
     * Runs the complete multi-turn voice dialogue in the caller's coroutine scope and suspends
     * until playback begins, an error ends the prompt, or the user cancels. Used by
     * DrivePromptService to execute 100% hands-free on the lock screen.
     */
    suspend fun startSessionAndAwaitCompletion(
        triggerDeviceName: String? = null,
        useTestDialogueMode: Boolean = false,
        skipDelay: Boolean = false,
        autoListenMic: Boolean = true
    ) {
        cancelSession()
        val job = launchSafe {
            runSessionInternal(triggerDeviceName, useTestDialogueMode, skipDelay, autoListenMic)
        }
        activeJob = job
        job.join()
    }

    private suspend fun runSessionInternal(
        triggerDeviceName: String?,
        useTestDialogueMode: Boolean,
        skipDelay: Boolean,
        autoListenMic: Boolean
    ) {
        cachedSettings = preferencesRepository.getSettings()
        val label = triggerDeviceName?.takeIf { it.isNotBlank() }
            ?: cachedSettings.primaryCarDisplayName()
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

        // Pause/silence anything currently playing across the whole selection process
        voiceTtsManager.beginSessionAudioHold(cachedSettings.duckAudioDuringSpeech)

        askCategory(autoListenMic)
    }

    private suspend fun askCategory(autoListenMic: Boolean) {
        val devicePrefix = _state.value.triggerDeviceName?.let { "Connected to $it. " } ?: ""
        val prompt = "${devicePrefix}What are you in the mood for — music, podcasts, or a book?"
        _state.update {
            it.copy(
                phase = DialoguePhase.SPEAKING,
                promptText = prompt,
                selectedCategory = null,
                activeAppName = null,
                activeAppPackage = null,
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
        activeJob = launchSafe {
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
        activeJob = launchSafe {
            val currentPrompt = _state.value.promptText
            val returnPhase = _state.value.phase
            if (currentPrompt.isBlank()) return@launchSafe
            _state.update { it.copy(phase = DialoguePhase.SPEAKING) }
            voiceTtsManager.speak(currentPrompt, cachedSettings)
            val resumePhase = if (returnPhase == DialoguePhase.SPEAKING || returnPhase == DialoguePhase.LISTENING) {
                DialoguePhase.AWAITING_CATEGORY
            } else returnPhase
            _state.update { it.copy(phase = resumePhase) }
        }
    }

    private suspend fun listenForCategory(attempt: Int = 0) {
        _state.update { it.copy(phase = DialoguePhase.LISTENING, statusDetail = "Listening...") }
        val remembered = mediaHistoryDao.getAllRecent()

        when (val result = voiceTtsManager.listenOnce(cachedSettings) { partial ->
            _state.update { it.copy(lastHeardText = partial) }
        }) {
            is ListenResult.Heard -> {
                _state.update { it.copy(lastHeardText = result.candidates.firstOrNull().orEmpty()) }
                when (val cmd = VoiceCommandParser.parseCategory(result.candidates, remembered)) {
                    is ParsedCommand.PlayRemembered -> playRememberedEntry(cmd.entry)
                    is ParsedCommand.PickCategory -> {
                        if (cmd.directResume && cmd.category != MediaCategory.PODCASTS) {
                            _state.update { it.copy(selectedCategory = cmd.category) }
                            handleQuickResume(cmd.category)
                        } else if (cmd.category == MediaCategory.PODCASTS && cmd.podcastModeHint != null) {
                            browseAndReadCategory(MediaCategory.PODCASTS, cmd.podcastModeHint, autoListenMic = true)
                        } else {
                            handleCategoryChosen(cmd.category, autoListenMic = true)
                        }
                    }
                    is ParsedCommand.ResumeCurrent -> handleQuickResume(_state.value.selectedCategory ?: MediaCategory.PODCASTS)
                    is ParsedCommand.Repeat -> {
                        _state.update { it.copy(phase = DialoguePhase.SPEAKING) }
                        voiceTtsManager.speak(_state.value.promptText, cachedSettings)
                        listenForCategory(attempt = attempt)
                    }
                    is ParsedCommand.Cancel -> finishCancelled()
                    else -> {
                        if (attempt < 2) {
                            val retry = "Sorry, I didn't catch that. Say music, podcasts, or a book."
                            _state.update { it.copy(phase = DialoguePhase.SPEAKING, promptText = retry) }
                            voiceTtsManager.speak(retry, cachedSettings)
                            listenForCategory(attempt = attempt + 1)
                        } else {
                            finishNoResponse("I'll pause here. Tap DriveCue whenever you're ready.")
                        }
                    }
                }
            }
            is ListenResult.Error -> {
                if (result.isUnavailable) {
                    voiceTtsManager.speak("Voice input isn't available right now. Check microphone permission in Setup.", cachedSettings)
                    voiceTtsManager.releaseSessionAudioHold()
                    _state.update {
                        it.copy(phase = DialoguePhase.AWAITING_CATEGORY, statusDetail = result.message)
                    }
                } else if (attempt < 1) {
                    val nudge = "Say music, podcasts, or a book."
                    _state.update { it.copy(phase = DialoguePhase.SPEAKING, promptText = nudge, statusDetail = result.message) }
                    voiceTtsManager.speak(nudge, cachedSettings)
                    listenForCategory(attempt = attempt + 1)
                } else {
                    finishNoResponse("No problem — ask again when you're ready.")
                }
            }
        }
    }

    private suspend fun finishNoResponse(spokenNote: String) {
        voiceTtsManager.speak(spokenNote, cachedSettings)
        voiceTtsManager.releaseSessionAudioHold()
        _state.update {
            it.copy(
                phase = DialoguePhase.IDLE,
                isActive = false,
                statusDetail = spokenNote
            )
        }
    }

    private suspend fun playRememberedEntry(entry: MediaHistoryEntity) {
        val cat = MediaCategory.entries.firstOrNull { it.displayName == entry.categoryName } ?: MediaCategory.MUSIC
        _state.update {
            it.copy(
                selectedCategory = cat,
                activeAppName = entry.appLabel
            )
        }
        val item = BrowseMediaItem(
            mediaId = entry.mediaId,
            title = entry.title,
            subtitle = entry.subtitle,
            isBrowsable = entry.isBrowsable,
            isPlayable = entry.isPlayable,
            isRemembered = true
        )
        selectItemInternal(item)
    }

    fun selectCategory(category: MediaCategory) {
        activeJob?.cancel()
        activeJob = launchSafe {
            cachedSettings = preferencesRepository.getSettings()
            handleCategoryChosen(category, autoListenMic = true)
        }
    }

    private suspend fun handleCategoryChosen(category: MediaCategory, autoListenMic: Boolean) {
        val slot = cachedSettings.slotFor(category)
        if (category == MediaCategory.PODCASTS) {
            val prompt = "Want to pick up your queue, hear recent episodes, or choose a show?"
            _state.update {
                it.copy(
                    selectedCategory = category,
                    activeAppName = slot.appLabel,
                    activeAppPackage = slot.packageName,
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

    private suspend fun listenForPodcastMode(attempt: Int = 0) {
        _state.update { it.copy(phase = DialoguePhase.LISTENING, statusDetail = "Queue, recent, or a show?") }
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
                    is ParsedCommand.PickCategory -> handleCategoryChosen(cmd.category, autoListenMic = true)
                    is ParsedCommand.GoBack -> askCategory(autoListenMic = true)
                    is ParsedCommand.Cancel -> finishCancelled()
                    is ParsedCommand.Repeat -> {
                        _state.update { it.copy(phase = DialoguePhase.SPEAKING) }
                        voiceTtsManager.speak(_state.value.promptText, cachedSettings)
                        listenForPodcastMode(attempt = attempt)
                    }
                    else -> {
                        if (attempt < 2) {
                            val retry = "Say queue, recent episodes, or shows."
                            _state.update { it.copy(phase = DialoguePhase.SPEAKING, promptText = retry) }
                            voiceTtsManager.speak(retry, cachedSettings)
                            listenForPodcastMode(attempt = attempt + 1)
                        } else {
                            finishNoResponse("I'll pause here. Tap DriveCue whenever you're ready.")
                        }
                    }
                }
            }
            is ListenResult.Error -> {
                if (result.isUnavailable) {
                    voiceTtsManager.releaseSessionAudioHold()
                    _state.update { it.copy(phase = DialoguePhase.AWAITING_PODCAST_MODE, statusDetail = result.message) }
                } else if (attempt < 1) {
                    val nudge = "Queue, recent, or shows?"
                    _state.update { it.copy(phase = DialoguePhase.SPEAKING, promptText = nudge, statusDetail = result.message) }
                    voiceTtsManager.speak(nudge, cachedSettings)
                    listenForPodcastMode(attempt = attempt + 1)
                } else {
                    finishNoResponse("No problem — ask again when you're ready.")
                }
            }
        }
    }

    fun selectPodcastMode(mode: PodcastBrowseMode) {
        activeJob?.cancel()
        activeJob = launchSafe {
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
                activeAppPackage = slot.packageName,
                phase = DialoguePhase.BROWSING_APP,
                statusDetail = if (it.isTestDialogueMode) "Picking options..." else "Checking ${slot.appLabel}...",
                errorMessage = null
            )
        }

        if (_state.value.isTestDialogueMode) {
            allLoadedItems = testDialogueItems(category, podcastMode)
            val folderLabel = when (category) {
                MediaCategory.MUSIC -> "Smart Picks"
                MediaCategory.PODCASTS -> when (podcastMode) {
                    PodcastBrowseMode.RESUME_QUEUE -> "Your Queue"
                    PodcastBrowseMode.RECENT_EPISODES -> "Recent Episodes"
                    PodcastBrowseMode.SHOWS -> "Your Shows"
                }
                MediaCategory.AUDIOBOOKS -> "Your Books"
            }
            readPage(folderLabel, pageIndex = 0, autoListenMic = autoListenMic, isSmartPicks = true)
            return
        }

        val history = mediaHistoryDao.getTopForCategory(category.displayName)
        mediaPlaybackController.disconnectIfPackage(slot.packageName)
        val browseResult = mediaBrowserRepository.loadSmartOptionsForCategory(slot, podcastMode, history)
        browseResult.onSuccess { smart ->
            if (smart.items.isEmpty()) {
                val msg = "${slot.appLabel} didn't return anything to play yet. Try opening it once or pinning a folder in Apps."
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
            readPage(smart.folderTitle, pageIndex = 0, autoListenMic = autoListenMic, isSmartPicks = smart.isSmartSuggestions)
        }.onFailure { err ->
            val msg = err.message ?: "Couldn't reach ${slot.appLabel}."
            _state.update {
                it.copy(
                    phase = DialoguePhase.ERROR,
                    promptText = msg,
                    errorMessage = msg,
                    statusDetail = "Check app connection in Apps tab"
                )
            }
            voiceTtsManager.speak("I couldn't connect to ${slot.appLabel}. Check the Apps tab when you're parked.", cachedSettings)
        }
    }

    private fun buildNaturalSpokenPrompt(
        slice: List<BrowseMediaItem>,
        pageIndex: Int,
        hasMore: Boolean,
        isSmartPicks: Boolean
    ): String {
        val cleaned = slice.map { VoiceCommandParser.cleanTitleForSpeech(it.title) }
        val moreHint = if (hasMore) " Or say more." else ""

        return when (cleaned.size) {
            1 -> "Up first is ${cleaned[0]}. Want me to play it?"
            2 -> if (pageIndex == 0 && slice[0].isRemembered) {
                "Want ${cleaned[0]} again, or ${cleaned[1]}?"
            } else {
                "I've got ${cleaned[0]}, or ${cleaned[1]}. Which one?"
            }
            else -> {
                val head = cleaned.dropLast(1).joinToString(", ")
                val tail = cleaned.last()
                val opener = when {
                    pageIndex > 0 -> "Next up: "
                    isSmartPicks && slice[0].isRemembered -> "How about ${cleaned[0]} again? Or I also have "
                    else -> "Here are a few picks: "
                }
                val body = if (pageIndex == 0 && isSmartPicks && slice[0].isRemembered) {
                    val rest = cleaned.drop(1)
                    if (rest.size == 1) rest[0]
                    else "${rest.dropLast(1).joinToString(", ")}, or ${rest.last()}"
                } else {
                    "$head, or $tail"
                }
                "$opener$body.$moreHint"
            }
        }
    }

    private suspend fun readPage(
        folderTitle: String,
        pageIndex: Int,
        autoListenMic: Boolean,
        isSmartPicks: Boolean = false
    ) {
        val pageSize = cachedSettings.maxSpokenItems.coerceIn(2, 6)
        val start = pageIndex * pageSize
        val slice = allLoadedItems.drop(start).take(pageSize)
        val hasMore = start + pageSize < allLoadedItems.size

        val prompt = buildNaturalSpokenPrompt(slice, pageIndex, hasMore, isSmartPicks)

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
        activeJob = launchSafe {
            val nextPage = _state.value.pageIndex + 1
            if (nextPage * cachedSettings.maxSpokenItems < allLoadedItems.size) {
                readPage(_state.value.currentFolderTitle ?: "Options", nextPage, autoListenMic = true)
            }
        }
    }

    private suspend fun listenForItemChoice(attempt: Int = 0) {
        _state.update { it.copy(phase = DialoguePhase.LISTENING, statusDetail = "Listening...") }
        val options = _state.value.currentOptions
        when (val result = voiceTtsManager.listenOnce(cachedSettings) { partial ->
            _state.update { it.copy(lastHeardText = partial) }
        }) {
            is ListenResult.Heard -> {
                _state.update { it.copy(lastHeardText = result.candidates.firstOrNull().orEmpty()) }
                when (val cmd = VoiceCommandParser.parseOption(result.candidates, options)) {
                    is ParsedCommand.PickOption -> selectItemInternal(options[cmd.index])
                    is ParsedCommand.PickCategory -> handleCategoryChosen(cmd.category, autoListenMic = true)
                    is ParsedCommand.MoreOptions -> {
                        if (_state.value.hasMoreOptions) showMoreOptions()
                        else {
                            voiceTtsManager.speak("That's all I found. Say a name or a number.", cachedSettings)
                            listenForItemChoice(attempt = attempt + 1)
                        }
                    }
                    is ParsedCommand.Repeat -> {
                        _state.update { it.copy(phase = DialoguePhase.SPEAKING) }
                        voiceTtsManager.speak(_state.value.promptText, cachedSettings)
                        listenForItemChoice(attempt = attempt)
                    }
                    is ParsedCommand.GoBack -> askCategory(autoListenMic = true)
                    is ParsedCommand.ResumeCurrent -> handleQuickResume(_state.value.selectedCategory ?: MediaCategory.PODCASTS)
                    is ParsedCommand.Cancel -> finishCancelled()
                    else -> {
                        if (attempt < 2) {
                            val retry = "Say a name or number, or say more."
                            _state.update { it.copy(phase = DialoguePhase.SPEAKING, statusDetail = retry) }
                            voiceTtsManager.speak(retry, cachedSettings)
                            listenForItemChoice(attempt = attempt + 1)
                        } else {
                            finishNoResponse("I'll pause here. Tap DriveCue whenever you're ready.")
                        }
                    }
                }
            }
            is ListenResult.Error -> {
                if (result.isUnavailable) {
                    voiceTtsManager.releaseSessionAudioHold()
                    _state.update { it.copy(phase = DialoguePhase.AWAITING_ITEM_CHOICE, statusDetail = result.message) }
                } else if (attempt < 1) {
                    val nudge = "Which one would you like?"
                    _state.update { it.copy(phase = DialoguePhase.SPEAKING, statusDetail = result.message) }
                    voiceTtsManager.speak(nudge, cachedSettings)
                    listenForItemChoice(attempt = attempt + 1)
                } else {
                    finishNoResponse("No problem — ask again when you're ready.")
                }
            }
        }
    }

    fun selectItem(item: BrowseMediaItem) {
        activeJob?.cancel()
        activeJob = launchSafe { selectItemInternal(item) }
    }

    private suspend fun selectItemInternal(item: BrowseMediaItem) {
        val category = _state.value.selectedCategory ?: MediaCategory.MUSIC
        val slot = cachedSettings.slotFor(category)

        // If item is a browsable show/folder (e.g., an AntennaPod show!), drill into episodes cleanly.
        if (item.isBrowsable && (!item.isPlayable || category == MediaCategory.PODCASTS)) {
            if (_state.value.isTestDialogueMode) {
                allLoadedItems = listOf(
                    BrowseMediaItem("test_ep1", "Latest from ${item.title}", "32 min", false, true),
                    BrowseMediaItem("test_ep2", "Previous Episode", "41 min", false, true)
                )
                readPage(item.title, pageIndex = 0, autoListenMic = true)
                return
            }

            _state.update {
                it.copy(phase = DialoguePhase.BROWSING_APP, statusDetail = "Loading ${item.title}...")
            }
            mediaPlaybackController.disconnectIfPackage(slot.packageName)
            val children = mediaBrowserRepository.browseChildren(
                slot.packageName,
                slot.serviceClassName,
                item.mediaId
            )
            val list = children.getOrNull()
            if (!list.isNullOrEmpty()) {
                allLoadedItems = list
                // Remember chosen podcast show so it surfaces faster next time!
                rememberSelection(slot.packageName, slot.appLabel, category, item)
                readPage(item.title, pageIndex = 0, autoListenMic = true)
                return
            }
            // If browsing returned empty, fall through and try playing the item directly
            if (!item.isPlayable) {
                val msg = "No episodes found in ${item.title}."
                voiceTtsManager.speak(msg, cachedSettings)
                _state.update { it.copy(phase = DialoguePhase.ERROR, errorMessage = msg, promptText = msg) }
                return
            }
        }

        // Confirm choice while audio is still paused, then release focus so the new app takes over cleanly
        val spokenTitle = VoiceCommandParser.cleanTitleForSpeech(item.title)
        _state.update {
            it.copy(
                phase = DialoguePhase.STARTING_PLAYBACK,
                activeAppName = slot.appLabel,
                activeAppPackage = slot.packageName,
                statusDetail = if (it.isTestDialogueMode) "Test mode complete" else "Starting $spokenTitle..."
            )
        }

        if (_state.value.isTestDialogueMode) {
            voiceTtsManager.speak("Test mode — would play $spokenTitle.", cachedSettings)
            voiceTtsManager.releaseSessionAudioHold()
            driveLogDao.insertLog(
                DriveLogEntity(
                    timestampMs = System.currentTimeMillis(),
                    triggerSource = _state.value.triggerDeviceName ?: "Manual Cockpit",
                    categoryName = category.displayName,
                    appLabel = slot.appLabel,
                    chosenTitle = item.title,
                    wasSuccessful = true,
                    isTestMode = true
                )
            )
            _state.update {
                it.copy(
                    phase = DialoguePhase.DONE,
                    promptText = "Test mode — would play $spokenTitle.",
                    launchedItemTitle = item.title,
                    errorMessage = null
                )
            }
            return
        }

        // Speak short handoff confirmation before releasing exclusive audio focus
        voiceTtsManager.speak("Playing $spokenTitle.", cachedSettings)
        voiceTtsManager.releaseSessionAudioHold()

        mediaPlaybackController.disconnectIfPackage(slot.packageName)
        val playResult = mediaBrowserRepository.playMediaItem(
            slot.packageName,
            slot.serviceClassName,
            item.mediaId
        )

        val success = playResult.isSuccess
        if (success) {
            rememberSelection(slot.packageName, slot.appLabel, category, item)
            mediaPlaybackController.attach(
                packageName = slot.packageName,
                serviceClassName = slot.serviceClassName,
                appLabel = slot.appLabel,
                category = category,
                initialTitle = item.title
            )
            if (cachedSettings.openMediaAppAfterChoice) {
                mediaPlaybackController.openMediaApp(slot.packageName)
            }
        } else {
            voiceTtsManager.speak(
                "${slot.appLabel} didn't start playback. You can try another option or open the app once.",
                cachedSettings
            )
        }

        driveLogDao.insertLog(
            DriveLogEntity(
                timestampMs = System.currentTimeMillis(),
                triggerSource = _state.value.triggerDeviceName ?: "Manual Cockpit",
                categoryName = category.displayName,
                appLabel = slot.appLabel,
                chosenTitle = item.title,
                wasSuccessful = success,
                isTestMode = false
            )
        )

        val finalPrompt = if (success) {
            "Playing $spokenTitle."
        } else {
            "${slot.appLabel} didn't start playback. Try another option or open the app once."
        }

        _state.update {
            it.copy(
                phase = if (success) DialoguePhase.DONE else DialoguePhase.ERROR,
                promptText = finalPrompt,
                launchedItemTitle = if (success) item.title else null,
                errorMessage = if (success) null else (playResult.exceptionOrNull()?.message ?: "Could not start playback in ${slot.appLabel}.")
            )
        }
    }

    private suspend fun rememberSelection(
        packageName: String,
        appLabel: String,
        category: MediaCategory,
        item: BrowseMediaItem
    ) {
        val existing = mediaHistoryDao.find(packageName, item.mediaId)
        mediaHistoryDao.upsert(
            MediaHistoryEntity(
                packageName = packageName,
                mediaId = item.mediaId,
                categoryName = category.displayName,
                appLabel = appLabel,
                title = item.title,
                subtitle = item.subtitle,
                isBrowsable = item.isBrowsable,
                isPlayable = item.isPlayable,
                playCount = (existing?.playCount ?: 0) + 1,
                lastPlayedMs = System.currentTimeMillis()
            )
        )
    }

    private suspend fun handleQuickResume(category: MediaCategory) {
        val slot = cachedSettings.slotFor(category)
        _state.update {
            it.copy(
                selectedCategory = category,
                activeAppName = slot.appLabel,
                activeAppPackage = slot.packageName,
                phase = DialoguePhase.STARTING_PLAYBACK,
                statusDetail = "Resuming ${slot.appLabel}..."
            )
        }
        if (_state.value.isTestDialogueMode) {
            voiceTtsManager.speak("Test mode — would resume ${slot.appLabel}.", cachedSettings)
            voiceTtsManager.releaseSessionAudioHold()
            _state.update {
                it.copy(
                    phase = DialoguePhase.DONE,
                    promptText = "Test mode — would resume ${slot.appLabel}.",
                    launchedItemTitle = "Resumed playback",
                    errorMessage = null
                )
            }
            return
        }

        voiceTtsManager.speak("Resuming ${slot.appLabel}.", cachedSettings)
        voiceTtsManager.releaseSessionAudioHold()

        mediaPlaybackController.disconnectIfPackage(slot.packageName)
        val result = mediaBrowserRepository.resumePlayback(slot.packageName, slot.serviceClassName)
        val ok = result.isSuccess
        if (ok) {
            mediaPlaybackController.attach(
                packageName = slot.packageName,
                serviceClassName = slot.serviceClassName,
                appLabel = slot.appLabel,
                category = category,
                initialTitle = slot.appLabel
            )
            if (cachedSettings.openMediaAppAfterChoice) {
                mediaPlaybackController.openMediaApp(slot.packageName)
            }
        } else {
            voiceTtsManager.speak("Couldn't resume ${slot.appLabel}.", cachedSettings)
        }
        val msg = if (ok) "Resuming ${slot.appLabel}." else "Couldn't resume ${slot.appLabel}."
        _state.update {
            it.copy(
                phase = if (ok) DialoguePhase.DONE else DialoguePhase.ERROR,
                promptText = msg,
                launchedItemTitle = if (ok) "Resumed playback" else null,
                errorMessage = if (ok) null else result.exceptionOrNull()?.message
            )
        }
    }

    fun goBackToCategories() {
        activeJob?.cancel()
        activeJob = launchSafe { askCategory(autoListenMic = false) }
    }

    private suspend fun finishCancelled() {
        voiceTtsManager.speak("Okay, drive safe.", cachedSettings)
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
        activeJob = launchSafe {
            val settings = preferencesRepository.getSettings()
            val sampleCar = settings.primaryCarDisplayName() ?: "your car"
            voiceTtsManager.speak(
                "Connected to $sampleCar. What are you in the mood for — music, podcasts, or a book?",
                settings
            )
        }
    }
}
