package com.example.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.DriveCueApp
import com.example.data.local.DriveLogEntity
import com.example.data.model.ActivePlaybackState
import com.example.data.model.BrowseMediaItem
import com.example.data.model.CategorySlotConfig
import com.example.data.model.DiscoveredMediaApp
import com.example.data.model.DriveCueSettings
import com.example.data.model.DriveSessionState
import com.example.data.model.MediaCategory
import com.example.data.model.PairedBluetoothDevice
import com.example.data.model.TtsEngineInfo
import com.example.media.PodcastBrowseMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class TreeBrowserUiState(
    val isOpen: Boolean = false,
    val slot: CategorySlotConfig? = null,
    val breadcrumb: List<Pair<String?, String>> = emptyList(),
    val items: List<BrowseMediaItem> = emptyList(),
    val isLoading: Boolean = false,
    val errorMessage: String? = null
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as DriveCueApp
    private val prefsRepo = app.preferencesRepository
    private val mediaRepo = app.mediaBrowserRepository
    private val btRepo = app.bluetoothDeviceRepository
    private val playbackController = app.mediaPlaybackController
    private val driveLogDao = app.database.driveLogDao()
    val sessionController = app.driveSessionController

    val settings: StateFlow<DriveCueSettings> = prefsRepo.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), DriveCueSettings())

    val sessionState: StateFlow<DriveSessionState> = sessionController.state

    val playbackState: StateFlow<ActivePlaybackState> = playbackController.playbackState

    val recentLogs: StateFlow<List<DriveLogEntity>> = driveLogDao.observeRecentLogs()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _discoveredApps = MutableStateFlow<List<DiscoveredMediaApp>>(emptyList())
    val discoveredApps: StateFlow<List<DiscoveredMediaApp>> = _discoveredApps.asStateFlow()

    private val _isScanningApps = MutableStateFlow(false)
    val isScanningApps: StateFlow<Boolean> = _isScanningApps.asStateFlow()

    private val _pairedDevices = MutableStateFlow<List<PairedBluetoothDevice>>(emptyList())
    val pairedDevices: StateFlow<List<PairedBluetoothDevice>> = _pairedDevices.asStateFlow()

    private val _hasBluetoothPermission = MutableStateFlow(btRepo.hasBluetoothPermission())
    val hasBluetoothPermission: StateFlow<Boolean> = _hasBluetoothPermission.asStateFlow()

    private val _ttsEngines = MutableStateFlow<List<TtsEngineInfo>>(emptyList())
    val ttsEngines: StateFlow<List<TtsEngineInfo>> = _ttsEngines.asStateFlow()

    private val _treeBrowser = MutableStateFlow(TreeBrowserUiState())
    val treeBrowser: StateFlow<TreeBrowserUiState> = _treeBrowser.asStateFlow()

    private val _statusBannerMessage = MutableStateFlow<String?>(null)
    val statusBannerMessage: StateFlow<String?> = _statusBannerMessage.asStateFlow()

    init {
        refreshAll()
        viewModelScope.launch {
            settings.collect { s ->
                _pairedDevices.value = btRepo.getPairedDevices(s.selectedCarAddresses, s.carDeviceAliases)
            }
        }
    }

    fun refreshAll() {
        refreshDiscoveredApps()
        refreshPairedDevices()
        refreshTtsEngines()
    }

    fun refreshDiscoveredApps() {
        viewModelScope.launch {
            _isScanningApps.value = true
            _discoveredApps.value = mediaRepo.discoverMediaApps()
            _isScanningApps.value = false
        }
    }

    fun refreshPairedDevices() {
        val granted = btRepo.hasBluetoothPermission()
        _hasBluetoothPermission.value = granted
        _pairedDevices.value = btRepo.getPairedDevices(
            settings.value.selectedCarAddresses,
            settings.value.carDeviceAliases
        )
    }

    fun refreshTtsEngines() {
        viewModelScope.launch {
            _ttsEngines.value = app.voiceTtsManager.getInstalledTtsEngines()
        }
    }

    fun clearBanner() {
        _statusBannerMessage.value = null
    }

    // --- Settings updates ---
    fun setAutoTriggerEnabled(enabled: Boolean) = viewModelScope.launch {
        prefsRepo.setAutoTriggerEnabled(enabled)
    }

    fun toggleCarDevice(device: PairedBluetoothDevice) = viewModelScope.launch {
        prefsRepo.toggleCarDevice(device.address, device.name)
    }

    fun renameCarDevice(device: PairedBluetoothDevice, alias: String) = viewModelScope.launch {
        prefsRepo.setCarDeviceAlias(device.address, alias)
        val label = alias.trim().ifEmpty { device.name }
        _statusBannerMessage.value = "TTS will now announce \"$label\""
    }

    fun setConnectDelay(seconds: Int) = viewModelScope.launch {
        prefsRepo.setConnectDelaySeconds(seconds)
    }

    fun setCooldownMinutes(minutes: Int) = viewModelScope.launch {
        prefsRepo.setCooldownMinutes(minutes)
    }

    fun setAutoOpenScreen(enabled: Boolean) = viewModelScope.launch {
        prefsRepo.setAutoOpenScreenOnTrigger(enabled)
    }

    fun setTtsEngine(packageName: String) = viewModelScope.launch {
        prefsRepo.setTtsEngine(packageName)
    }

    fun setTtsSpeechRate(rate: Float) = viewModelScope.launch {
        prefsRepo.setTtsSpeechRate(rate)
    }

    fun setTtsPitch(pitch: Float) = viewModelScope.launch {
        prefsRepo.setTtsPitch(pitch)
    }

    fun setDuckAudio(enabled: Boolean) = viewModelScope.launch {
        prefsRepo.setDuckAudio(enabled)
    }

    fun setMaxSpokenItems(count: Int) = viewModelScope.launch {
        prefsRepo.setMaxSpokenItems(count)
    }

    fun setPreferOfflineSpeech(enabled: Boolean) = viewModelScope.launch {
        prefsRepo.setPreferOfflineSpeech(enabled)
    }

    fun setForceDarkCockpit(enabled: Boolean) = viewModelScope.launch {
        prefsRepo.setForceDarkCockpit(enabled)
    }

    fun setUseDynamicColor(enabled: Boolean) = viewModelScope.launch {
        prefsRepo.setUseDynamicColor(enabled)
    }

    fun setShowTestingTools(enabled: Boolean) = viewModelScope.launch {
        prefsRepo.setShowTestingTools(enabled)
    }

    fun setOpenMediaAppAfterChoice(enabled: Boolean) = viewModelScope.launch {
        prefsRepo.setOpenMediaAppAfterChoice(enabled)
    }

    fun assignAppToCategory(category: MediaCategory, appInfo: DiscoveredMediaApp) {
        viewModelScope.launch {
            prefsRepo.saveCategorySlot(
                CategorySlotConfig(
                    category = category,
                    packageName = appInfo.packageName,
                    serviceClassName = appInfo.serviceClassName,
                    appLabel = appInfo.label
                )
            )
            _statusBannerMessage.value = "Assigned ${appInfo.label} to ${category.displayName}"
        }
    }

    fun pinFolderForSlot(slot: CategorySlotConfig, item: BrowseMediaItem, isSecondary: Boolean) {
        viewModelScope.launch {
            val updated = if (isSecondary) {
                slot.copy(secondaryFolderId = item.mediaId, secondaryFolderTitle = item.title)
            } else {
                slot.copy(primaryFolderId = item.mediaId, primaryFolderTitle = item.title)
            }
            prefsRepo.saveCategorySlot(updated)
            _treeBrowser.update { it.copy(slot = updated) }
            val slotRole = if (isSecondary) "recent/secondary" else "primary"
            _statusBannerMessage.value = "Pinned '${item.title}' as $slotRole folder for ${slot.appLabel}"
        }
    }

    fun clearPinnedFolders(slot: CategorySlotConfig) {
        viewModelScope.launch {
            val updated = slot.copy(
                primaryFolderId = null,
                primaryFolderTitle = null,
                secondaryFolderId = null,
                secondaryFolderTitle = null
            )
            prefsRepo.saveCategorySlot(updated)
            _statusBannerMessage.value = "Reset folder pins for ${slot.appLabel}"
        }
    }

    // --- Live Media Tree Browser ---
    fun openTreeBrowser(slot: CategorySlotConfig) {
        _treeBrowser.value = TreeBrowserUiState(
            isOpen = true,
            slot = slot,
            breadcrumb = listOf(null to "${slot.appLabel} Root"),
            isLoading = true
        )
        loadBrowserFolder(slot, null)
    }

    fun navigateIntoFolder(item: BrowseMediaItem) {
        val current = _treeBrowser.value
        val slot = current.slot ?: return
        if (!item.isBrowsable) return
        _treeBrowser.update {
            it.copy(
                breadcrumb = it.breadcrumb + (item.mediaId to item.title),
                isLoading = true,
                errorMessage = null
            )
        }
        loadBrowserFolder(slot, item.mediaId)
    }

    fun navigateBrowserUp() {
        val current = _treeBrowser.value
        val slot = current.slot ?: return
        if (current.breadcrumb.size <= 1) {
            closeTreeBrowser()
            return
        }
        val newTrail = current.breadcrumb.dropLast(1)
        _treeBrowser.update { it.copy(breadcrumb = newTrail, isLoading = true, errorMessage = null) }
        loadBrowserFolder(slot, newTrail.last().first)
    }

    fun closeTreeBrowser() {
        _treeBrowser.value = TreeBrowserUiState(isOpen = false)
    }

    fun testPlayItemFromBrowser(item: BrowseMediaItem) {
        val slot = _treeBrowser.value.slot ?: return
        viewModelScope.launch {
            playbackController.disconnectIfPackage(slot.packageName)
            val result = mediaRepo.playMediaItem(slot.packageName, slot.serviceClassName, item.mediaId)
            _statusBannerMessage.value = if (result.isSuccess) {
                "Sent play command for '${item.title}' to ${slot.appLabel}"
            } else {
                result.exceptionOrNull()?.message ?: "Failed to play item"
            }
        }
    }

    private fun loadBrowserFolder(slot: CategorySlotConfig, parentId: String?) {
        viewModelScope.launch {
            playbackController.disconnectIfPackage(slot.packageName)
            val result = mediaRepo.browseChildren(slot.packageName, slot.serviceClassName, parentId)
            result.onSuccess { list ->
                _treeBrowser.update {
                    it.copy(items = list, isLoading = false, errorMessage = null)
                }
            }.onFailure { err ->
                _treeBrowser.update {
                    it.copy(
                        items = emptyList(),
                        isLoading = false,
                        errorMessage = err.message ?: "Unable to connect to ${slot.appLabel}"
                    )
                }
            }
        }
    }

    // --- Voice / Drive controls ---
    fun startDriveSession(deviceName: String? = null, testMode: Boolean = false) {
        sessionController.startSession(
            triggerDeviceName = deviceName,
            useTestDialogueMode = testMode,
            skipDelay = true,
            autoListenMic = true
        )
    }

    fun startCategoryDirect(category: MediaCategory, testMode: Boolean = false) {
        sessionController.startSession(useTestDialogueMode = testMode, skipDelay = true, autoListenMic = false)
        sessionController.selectCategory(category)
    }

    fun selectPodcastMode(mode: PodcastBrowseMode) = sessionController.selectPodcastMode(mode)

    fun testVoiceGreeting() = sessionController.testVoiceGreeting()

    fun togglePlayPause() = playbackController.togglePlayPause()

    fun skipNext() = playbackController.skipNext()

    fun skipPrevious() = playbackController.skipPrevious()

    fun seekBy(deltaMs: Long) = playbackController.seekBy(deltaMs)

    fun stopAndDismissPlayer() = playbackController.stopAndDisconnect()

    fun openActiveMediaApp() {
        val opened = playbackController.openActiveApp()
        if (!opened) {
            _statusBannerMessage.value = "Couldn't open the media app."
        }
    }

    fun openMediaApp(packageName: String) {
        val opened = playbackController.openMediaApp(packageName)
        if (!opened) {
            _statusBannerMessage.value = "Couldn't open the selected app."
        }
    }

    fun clearDriveLogs() = viewModelScope.launch { driveLogDao.clearAll() }

    // --- External system intents (zero restricted permissions) ---
    fun openStoreListing(packageName: String) {
        val intent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("https://play.google.com/store/apps/details?id=$packageName")
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { app.startActivity(intent) }
    }

    fun openBatteryOptimizationSettings() {
        val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { app.startActivity(intent) }
    }

    fun openSystemTtsSettings() {
        val intent = Intent("com.android.settings.TTS_SETTINGS").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { app.startActivity(intent) }
    }
}
