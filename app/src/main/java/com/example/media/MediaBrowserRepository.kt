package com.example.media

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.support.v4.media.MediaBrowserCompat
import android.support.v4.media.session.MediaControllerCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.media.MediaBrowserServiceCompat
import com.example.data.local.MediaHistoryEntity
import com.example.data.model.BrowseMediaItem
import com.example.data.model.CategorySlotConfig
import com.example.data.model.DiscoveredMediaApp
import com.example.data.model.MediaCategory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

data class SmartBrowseResult(
    val folderTitle: String,
    val items: List<BrowseMediaItem>,
    val isSmartSuggestions: Boolean = false
)

enum class PodcastBrowseMode {
    RESUME_QUEUE,
    RECENT_EPISODES,
    SHOWS
}

/**
 * Integrates with external media apps using Android's MediaBrowserServiceCompat API —
 * the exact same protocol Android Auto and Google Maps use.
 *
 * Key design choices:
 * - Smart multi-level crawling for Plexamp/Music & Absorb/Audiobooks so drivers get
 *   directly playable picks instead of navigating nested folders by voice.
 * - Playback confirmation holds the MediaBrowser connection alive until the target app
 *   reports STATE_PLAYING or STATE_BUFFERING (fixing cold-start drops in AntennaPod!),
 *   with an automatic play() nudge when a service queues an item without starting audio.
 * - Still disconnects cleanly right after playback begins for minimal battery draw.
 */
class MediaBrowserRepository(private val context: Context) {

    companion object {
        private const val CONNECT_TIMEOUT_MS = 7000L
        private const val CONNECT_FALLBACK_TIMEOUT_MS = 4500L
        private const val LOAD_TIMEOUT_MS = 5500L
        private const val CRAWL_SUBFOLDER_TIMEOUT_MS = 2800L
        private const val CRAWL_TOTAL_BUDGET_MS = 9500L
        private const val PLAYBACK_CONFIRM_TIMEOUT_MS = 6000L
        private const val MEDIA3_LIBRARY_ACTION = "androidx.media3.session.MediaLibraryService"
        private const val MEDIA3_SESSION_ACTION = "androidx.media3.session.MediaSessionService"
    }

    private data class ServiceCandidate(
        val component: ComponentName,
        val priority: Int,
        val isMedia3: Boolean
    )

    private fun queryServiceCandidates(packageName: String? = null): List<ServiceCandidate> {
        val pm = context.packageManager
        val actions = listOf(
            Triple(MediaBrowserServiceCompat.SERVICE_INTERFACE, 3, false),
            Triple(MEDIA3_LIBRARY_ACTION, 2, true),
            Triple(MEDIA3_SESSION_ACTION, 1, true)
        )

        val candidates = mutableListOf<ServiceCandidate>()
        val seen = mutableSetOf<String>()

        for ((action, priority, isMedia3) in actions) {
            val intent = Intent(action).apply {
                if (!packageName.isNullOrBlank()) setPackage(packageName)
            }
            val resolveInfos = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.queryIntentServices(intent, PackageManager.ResolveInfoFlags.of(0))
                } else {
                    @Suppress("DEPRECATION")
                    pm.queryIntentServices(intent, 0)
                }
            }.getOrDefault(emptyList())

            for (info in resolveInfos) {
                val serviceInfo = info.serviceInfo ?: continue
                val key = "${serviceInfo.packageName}/${serviceInfo.name}"
                if (seen.add(key)) {
                    candidates.add(
                        ServiceCandidate(
                            component = ComponentName(serviceInfo.packageName, serviceInfo.name),
                            priority = priority,
                            isMedia3 = isMedia3
                        )
                    )
                }
            }
        }
        return candidates
    }

    suspend fun discoverMediaApps(): List<DiscoveredMediaApp> = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val discovered = linkedMapOf<String, DiscoveredMediaApp>()
        val bestPriority = mutableMapOf<String, Int>()

        for (candidate in queryServiceCandidates()) {
            val pkg = candidate.component.packageName
            val cls = candidate.component.className
            val label = runCatching {
                pm.getApplicationInfo(pkg, 0).loadLabel(pm).toString()
            }.getOrDefault(pkg)

            val presetFor = MediaCategory.entries.firstOrNull {
                it.presetPackage == pkg || it.fallbackPackage == pkg
            }

            val existing = discovered[pkg]
            val currentBest = bestPriority[pkg] ?: 0
            // Never overwrite a browsable MediaBrowserService (priority 3) or MediaLibraryService (2)
            // with a non-browsable MediaSessionService (1) — fixes Plexamp discovery!
            val shouldReplaceClass = existing == null || !existing.isInstalled || candidate.priority > currentBest
            val hasMedia3 = existing?.supportsMedia3 == true || candidate.isMedia3

            if (shouldReplaceClass) {
                bestPriority[pkg] = candidate.priority
                discovered[pkg] = DiscoveredMediaApp(
                    packageName = pkg,
                    serviceClassName = cls,
                    label = label,
                    isInstalled = true,
                    isPresetFor = presetFor,
                    supportsMedia3 = hasMedia3
                )
            } else if (existing != null && hasMedia3 != existing.supportsMedia3) {
                discovered[pkg] = existing.copy(supportsMedia3 = hasMedia3)
            }
        }

        for (category in MediaCategory.entries) {
            if (!discovered.containsKey(category.presetPackage)) {
                val installed = isPackageInstalled(category.presetPackage)
                val fallbackInstalled = category.fallbackPackage?.let { isPackageInstalled(it) } == true
                if (!installed && fallbackInstalled && category.fallbackPackage != null && !discovered.containsKey(category.fallbackPackage)) {
                    discovered[category.fallbackPackage] = DiscoveredMediaApp(
                        packageName = category.fallbackPackage,
                        serviceClassName = "",
                        label = "Audiobookshelf",
                        isInstalled = true,
                        isPresetFor = category
                    )
                }
                if (!discovered.containsKey(category.presetPackage)) {
                    discovered[category.presetPackage] = DiscoveredMediaApp(
                        packageName = category.presetPackage,
                        serviceClassName = "",
                        label = category.presetAppName,
                        isInstalled = installed,
                        isPresetFor = category
                    )
                }
            }
        }

        discovered.values.sortedWith(
            compareByDescending<DiscoveredMediaApp> { it.isInstalled }
                .thenByDescending { it.isPresetFor != null }
                .thenBy { it.label.lowercase() }
        )
    }

    fun isPackageInstalled(packageName: String): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    packageName,
                    PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(packageName, 0)
            }
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
    }

    suspend fun resolveServiceCandidates(
        packageName: String,
        preferredClassName: String
    ): List<ComponentName> = withContext(Dispatchers.IO) {
        val discovered = queryServiceCandidates(packageName)
            .sortedByDescending { it.priority }

        val ordered = mutableListOf<ComponentName>()
        val seen = mutableSetOf<String>()
        fun addUnique(c: ComponentName) {
            if (seen.add(c.className)) ordered.add(c)
        }

        // Prefer the saved service class ONLY if it is a high-priority browsable service (MediaBrowserService or MediaLibraryService)
        val preferredBrowsable = if (preferredClassName.isNotBlank()) {
            discovered.firstOrNull { it.component.className == preferredClassName && it.priority >= 2 }
        } else null
        preferredBrowsable?.let { addUnique(it.component) }

        // Next, try all browsable services ordered by priority (MediaBrowserServiceCompat first)
        discovered.filter { it.priority >= 2 }.forEach { addUnique(it.component) }

        // Then try saved class name if distinct (handles custom exported services)
        if (preferredClassName.isNotBlank() && discovered.any { it.component.className == preferredClassName }) {
            addUnique(ComponentName(packageName, preferredClassName))
        }

        // Finally try remaining session services
        discovered.forEach { addUnique(it.component) }

        // If queryIntentServices returned nothing (e.g. unusual OEM visibility), still try preferredClassName as last resort
        if (ordered.isEmpty() && preferredClassName.isNotBlank()) {
            addUnique(ComponentName(packageName, preferredClassName))
        }
        ordered
    }

    suspend fun resolveServiceComponent(
        packageName: String,
        preferredClassName: String
    ): ComponentName? = resolveServiceCandidates(packageName, preferredClassName).firstOrNull()

    suspend fun browseChildren(
        packageName: String,
        serviceClassName: String,
        parentId: String? = null,
        preferSuggested: Boolean = false
    ): Result<List<BrowseMediaItem>> {
        val candidates = resolveServiceCandidates(packageName, serviceClassName)
        if (candidates.isEmpty()) {
            return Result.failure(
                IllegalStateException("No Android Auto MediaBrowserService found for $packageName")
            )
        }

        val rootHints = Bundle().apply {
            if (preferSuggested) {
                putBoolean(MediaBrowserServiceCompat.BrowserRoot.EXTRA_SUGGESTED, true)
            }
        }

        return withContext(Dispatchers.Main) {
            connectAndUseBrowserWithFallback(candidates, rootHints) { browser ->
                val targetId = parentId ?: browser.root
                if (targetId.isNullOrBlank()) {
                    return@connectAndUseBrowserWithFallback Result.failure(
                        IllegalStateException("Media app returned an empty browse root")
                    )
                }
                loadChildrenSuspend(browser, targetId)
            }
        }
    }

    /**
     * Category-aware smart media discovery:
     * - MUSIC (Plexamp etc.): crawls across Stations/Radios, Mixes, Playlists, Recent, and Favorites
     *   in one pass to return directly playable picks — never dumps folders at a driving user!
     * - AUDIOBOOKS (Absorb etc.): crawls past "In Progress" / "Continue Listening" folders straight
     *   to playable books.
     * - PODCASTS (AntennaPod etc.): respects Queue / Recent Episodes / Shows modes.
     * Always boosts previously selected items from [history] to the very top!
     */
    suspend fun loadSmartOptionsForCategory(
        slot: CategorySlotConfig,
        podcastMode: PodcastBrowseMode = PodcastBrowseMode.RECENT_EPISODES,
        history: List<MediaHistoryEntity> = emptyList()
    ): Result<SmartBrowseResult> {
        val candidates = resolveServiceCandidates(slot.packageName, slot.serviceClassName)
        if (candidates.isEmpty()) {
            return Result.failure(
                IllegalStateException("${slot.appLabel} isn't exposing a browsable media service on this device.")
            )
        }

        val rootHints = Bundle().apply {
            if (slot.category == MediaCategory.AUDIOBOOKS || podcastMode == PodcastBrowseMode.RESUME_QUEUE) {
                putBoolean(MediaBrowserServiceCompat.BrowserRoot.EXTRA_SUGGESTED, true)
            }
        }

        val relevantHistory = history.filter { it.packageName == slot.packageName }

        return withContext(Dispatchers.Main) {
            connectAndUseBrowserWithFallback(candidates, rootHints) { browser ->
                // 1. Honor explicitly pinned folders first (if user configured one in Apps)
                val pinnedId = when (slot.category) {
                    MediaCategory.PODCASTS -> when (podcastMode) {
                        PodcastBrowseMode.RESUME_QUEUE -> slot.primaryFolderId
                        PodcastBrowseMode.RECENT_EPISODES -> slot.secondaryFolderId ?: slot.primaryFolderId
                        PodcastBrowseMode.SHOWS -> slot.secondaryFolderId
                    }
                    else -> slot.primaryFolderId
                }

                if (!pinnedId.isNullOrBlank()) {
                    val pinnedResult = loadChildrenSuspend(browser, pinnedId)
                    val items = pinnedResult.getOrDefault(emptyList())
                    if (items.isNotEmpty()) {
                        val ranked = rankWithHistory(items, relevantHistory, slot.category)
                        return@connectAndUseBrowserWithFallback Result.success(
                            SmartBrowseResult(
                                folderTitle = slot.primaryFolderTitle ?: slot.appLabel,
                                items = ranked,
                                isSmartSuggestions = true
                            )
                        )
                    }
                }

                val rootId = browser.root
                if (rootId.isNullOrBlank()) {
                    return@connectAndUseBrowserWithFallback Result.failure(
                        IllegalStateException("${slot.appLabel} returned an empty browse root.")
                    )
                }

                val rootItemsResult = loadChildrenSuspend(browser, rootId)
                val rootItems = rootItemsResult.getOrElse {
                    return@connectAndUseBrowserWithFallback Result.failure(it)
                }
                if (rootItems.isEmpty()) {
                    return@connectAndUseBrowserWithFallback Result.success(
                        SmartBrowseResult(slot.appLabel, emptyList())
                    )
                }

                // 2. For MUSIC (especially Plexamp), crawl folders with a bounded budget so slow subfolders
                //    never time out or discard the root items that already loaded.
                if (slot.category == MediaCategory.MUSIC) {
                    val crawled = crawlPlayableSuggestions(
                        browser = browser,
                        rootItems = rootItems,
                        priorityKeywords = listOf(
                            "station", "radio", "mix", "recent", "playlist", "favorite", "favour", "top", "discover"
                        ),
                        maxFolders = 4,
                        maxDepth = 2
                    )
                    val finalItems = if (crawled.isNotEmpty()) {
                        rankWithHistory(crawled, relevantHistory, MediaCategory.MUSIC)
                    } else {
                        val fallbackHistory = relevantHistory.filter { it.isPlayable }.map {
                            BrowseMediaItem(
                                mediaId = it.mediaId,
                                title = it.title,
                                subtitle = "Played before",
                                isBrowsable = it.isBrowsable,
                                isPlayable = true,
                                isRemembered = true,
                                suggestionReason = "Your favorite"
                            )
                        }
                        (fallbackHistory + rootItems).distinctBy { it.mediaId }
                    }
                    return@connectAndUseBrowserWithFallback Result.success(
                        SmartBrowseResult(
                            folderTitle = "${slot.appLabel} Picks",
                            items = finalItems,
                            isSmartSuggestions = true
                        )
                    )
                }

                    // 3. For AUDIOBOOKS (Absorb / Audiobookshelf), crawl past folders straight to playable books
                    if (slot.category == MediaCategory.AUDIOBOOKS) {
                        val crawled = crawlPlayableSuggestions(
                            browser = browser,
                            rootItems = rootItems,
                            priorityKeywords = listOf(
                                "continue", "in progress", "current", "reading", "listening", "recent", "download", "book"
                            ),
                            maxFolders = 4,
                            maxDepth = 2
                        )
                        val finalItems = if (crawled.isNotEmpty()) {
                            rankWithHistory(crawled, relevantHistory, MediaCategory.AUDIOBOOKS)
                        } else {
                            rankWithHistory(rootItems, relevantHistory, MediaCategory.AUDIOBOOKS)
                        }
                        return@connectAndUseBrowserWithFallback Result.success(
                            SmartBrowseResult(
                                folderTitle = "Your Books",
                                items = finalItems,
                                isSmartSuggestions = true
                            )
                        )
                    }

                    // 4. PODCASTS (AntennaPod etc.): smartly match requested mode
                    val keywords = when (podcastMode) {
                        PodcastBrowseMode.RESUME_QUEUE -> listOf("queue", "continue", "current", "playing", "inbox", "episode")
                        PodcastBrowseMode.RECENT_EPISODES -> listOf("episode", "latest", "recent", "new", "inbox", "download", "queue")
                        PodcastBrowseMode.SHOWS -> listOf("podcast", "subscription", "show", "feed")
                    }

                    val bestFolder = rootItems
                        .filter { it.isBrowsable }
                        .maxByOrNull { item ->
                            val hay = "${item.title} ${item.subtitle.orEmpty()}".lowercase()
                            val idx = keywords.indexOfFirst { kw -> hay.contains(kw) }
                            if (idx >= 0) (keywords.size - idx) else 0
                        }

                    val bestScore = bestFolder?.let { item ->
                        val hay = "${item.title} ${item.subtitle.orEmpty()}".lowercase()
                        keywords.count { hay.contains(it) }
                    } ?: 0

                    if (bestFolder != null && bestScore > 0) {
                        val children = loadChildrenSuspend(browser, bestFolder.mediaId).getOrDefault(emptyList())
                        if (children.isNotEmpty()) {
                            val ranked = rankWithHistory(children, relevantHistory, MediaCategory.PODCASTS)
                            return@connectAndUseBrowserWithFallback Result.success(
                                SmartBrowseResult(
                                    folderTitle = bestFolder.title,
                                    items = ranked,
                                    isSmartSuggestions = podcastMode != PodcastBrowseMode.SHOWS
                                )
                            )
                        }
                    }

                    // Fallback: if root already has playable items, rank them; otherwise browse first folder
                    val playableRoot = rootItems.filter { it.isPlayable }
                    val items = if (playableRoot.isNotEmpty() && podcastMode != PodcastBrowseMode.SHOWS) {
                        playableRoot
                    } else rootItems

                    Result.success(
                        SmartBrowseResult(
                            folderTitle = slot.appLabel,
                            items = rankWithHistory(items, relevantHistory, MediaCategory.PODCASTS)
                        )
                    )
            }
        }
    }

    /**
     * Traverses top-ranked browsable containers (e.g., Plexamp's Playlists, Stations, Recent, Mixes)
     * up to [maxDepth] to collect directly playable items with human-readable suggestion tags.
     */
    private suspend fun crawlPlayableSuggestions(
        browser: MediaBrowserCompat,
        rootItems: List<BrowseMediaItem>,
        priorityKeywords: List<String>,
        maxFolders: Int,
        maxDepth: Int
    ): List<BrowseMediaItem> {
        val collected = mutableListOf<BrowseMediaItem>()
        val seenIds = mutableSetOf<String>()
        val seenTitles = mutableSetOf<String>()

        fun addPlayable(item: BrowseMediaItem, reason: String?) {
            val key = item.title.lowercase().trim()
            if (seenIds.add(item.mediaId) && seenTitles.add(key)) {
                collected.add(
                    item.copy(
                        subtitle = item.subtitle ?: reason,
                        suggestionReason = reason
                    )
                )
            }
        }

        // Include directly playable items right at root
        rootItems.filter { it.isPlayable && !it.isBrowsable }.forEach {
            addPlayable(it, "Quick pick")
        }

        val rankedFolders = rootItems
            .filter { it.isBrowsable }
            .sortedByDescending { item ->
                val hay = "${item.title} ${item.subtitle.orEmpty()}".lowercase()
                val idx = priorityKeywords.indexOfFirst { kw -> hay.contains(kw) }
                if (idx >= 0) (priorityKeywords.size - idx) * 2 else 0
            }
            .take(maxFolders)

        val startedAt = System.currentTimeMillis()
        for (folder in rankedFolders) {
            if (collected.size >= 18) break
            if (System.currentTimeMillis() - startedAt > CRAWL_TOTAL_BUDGET_MS) break
            delay(50L)
            val children = loadChildrenSuspend(browser, folder.mediaId, CRAWL_SUBFOLDER_TIMEOUT_MS)
                .getOrDefault(emptyList())
            val reasonLabel = folder.title.take(24)

            val playableChildren = children.filter { it.isPlayable }
            playableChildren.take(8).forEach { addPlayable(it, reasonLabel) }

            // If a folder contains mostly sub-folders (like Plexamp "Library" -> "Playlists" / "Stations"), peek one level deeper
            if (playableChildren.size < 3 && maxDepth > 1 && collected.size < 12) {
                val subFolders = children
                    .filter { it.isBrowsable && !it.isPlayable }
                    .sortedByDescending { sub ->
                        val hay = sub.title.lowercase()
                        val idx = priorityKeywords.indexOfFirst { kw -> hay.contains(kw) }
                        if (idx >= 0) (priorityKeywords.size - idx) else 0
                    }
                    .take(2)

                for (sub in subFolders) {
                    if (collected.size >= 18) break
                    if (System.currentTimeMillis() - startedAt > CRAWL_TOTAL_BUDGET_MS) break
                    delay(50L)
                    val grandChildren = loadChildrenSuspend(browser, sub.mediaId, CRAWL_SUBFOLDER_TIMEOUT_MS)
                        .getOrDefault(emptyList())
                    grandChildren.filter { it.isPlayable }.take(6).forEach {
                        addPlayable(it, sub.title.take(24))
                    }
                }
            }
        }

        return collected
    }

    private fun rankWithHistory(
        items: List<BrowseMediaItem>,
        history: List<MediaHistoryEntity>,
        category: MediaCategory
    ): List<BrowseMediaItem> {
        val historyById = history.associateBy { it.mediaId }
        val historyByTitle = history.associateBy { it.title.lowercase().trim() }
        val now = System.currentTimeMillis()

        val scored = items.map { item ->
            val h = historyById[item.mediaId] ?: historyByTitle[item.title.lowercase().trim()]
            var score = 0.0
            var remembered = false
            var reason = item.suggestionReason

            if (h != null) {
                remembered = true
                val ageDays = ((now - h.lastPlayedMs).coerceAtLeast(0L)) / (1000.0 * 60.0 * 60.0 * 24.0)
                val recencyBoost = (14.0 - ageDays.coerceAtMost(14.0))
                score += 50.0 + (h.playCount * 8.0) + recencyBoost
                reason = if (h.playCount >= 2) "Frequent pick" else "Played recently"
            }

            if (category == MediaCategory.MUSIC) {
                val hay = "${item.title} ${item.subtitle.orEmpty()} ${item.suggestionReason.orEmpty()}".lowercase()
                if (hay.contains("station") || hay.contains("radio")) score += 18.0
                if (hay.contains("mix")) score += 16.0
                if (hay.contains("recent")) score += 12.0
                if (hay.contains("playlist")) score += 10.0
            }

            item.copy(isRemembered = remembered, suggestionReason = reason) to score
        }

        val sorted = scored.sortedByDescending { it.second }.map { it.first }

        // If user has remembered playable favorites that didn't show up in this browse page, weave up to 2 on top
        val existingIds = sorted.map { it.mediaId }.toSet()
        val pinnedFromHistory = history
            .filter { it.isPlayable && !existingIds.contains(it.mediaId) }
            .take(if (category == MediaCategory.MUSIC) 2 else 1)
            .map {
                BrowseMediaItem(
                    mediaId = it.mediaId,
                    title = it.title,
                    subtitle = if (it.playCount >= 2) "Frequent pick" else "Played recently",
                    isBrowsable = it.isBrowsable,
                    isPlayable = true,
                    isRemembered = true,
                    suggestionReason = if (it.playCount >= 2) "Frequent pick" else "Played recently"
                )
            }

        return (pinnedFromHistory + sorted).distinctBy { it.mediaId }
    }

    /**
     * Triggers playback via MediaControllerCompat.transportControls AND holds the service
     * connection alive until the target app reports STATE_PLAYING / STATE_BUFFERING (or
     * STATE_ERROR), fixing cold-start teardown drops on AntennaPod and similar players.
     */
    suspend fun playMediaItem(
        packageName: String,
        serviceClassName: String,
        mediaId: String
    ): Result<Unit> {
        val candidates = resolveServiceCandidates(packageName, serviceClassName)
        if (candidates.isEmpty()) {
            return Result.failure(IllegalStateException("Media service not found for $packageName"))
        }

        return withContext(Dispatchers.Main) {
            connectAndUseBrowserWithFallback(candidates, Bundle()) { browser ->
                sendAndConfirmPlayback(browser) { controller ->
                    controller.transportControls.playFromMediaId(mediaId, null)
                }
            }
        }
    }

    suspend fun resumePlayback(
        packageName: String,
        serviceClassName: String
    ): Result<Unit> {
        val candidates = resolveServiceCandidates(packageName, serviceClassName)
        if (candidates.isEmpty()) {
            return Result.failure(IllegalStateException("Media service not found for $packageName"))
        }

        return withContext(Dispatchers.Main) {
            connectAndUseBrowserWithFallback(candidates, Bundle()) { browser ->
                sendAndConfirmPlayback(browser) { controller ->
                    controller.transportControls.play()
                }
            }
        }
    }

    private suspend fun sendAndConfirmPlayback(
        browser: MediaBrowserCompat,
        command: (MediaControllerCompat) -> Unit
    ): Result<Unit> {
        return try {
            val controller = MediaControllerCompat(context, browser.sessionToken)

            val confirmed = withTimeoutOrNull(PLAYBACK_CONFIRM_TIMEOUT_MS) {
                suspendCancellableCoroutine { cont ->
                    var callbackRef: MediaControllerCompat.Callback? = null
                    var nudgeJob: kotlinx.coroutines.Job? = null

                    val cleanup = {
                        nudgeJob?.cancel()
                        callbackRef?.let { runCatching { controller.unregisterCallback(it) } }
                        Unit
                    }

                    val cb = object : MediaControllerCompat.Callback() {
                        override fun onPlaybackStateChanged(state: PlaybackStateCompat?) {
                            val s = state?.state ?: return
                            when (s) {
                                PlaybackStateCompat.STATE_PLAYING,
                                PlaybackStateCompat.STATE_BUFFERING -> {
                                    cleanup()
                                    if (cont.isActive) cont.resume(Result.success(Unit))
                                }
                                PlaybackStateCompat.STATE_ERROR -> {
                                    cleanup()
                                    val msg = state.errorMessage?.toString()?.takeIf { it.isNotBlank() }
                                        ?: "Player reported an error starting this item."
                                    if (cont.isActive) cont.resume(Result.failure(IllegalStateException(msg)))
                                }
                                else -> Unit
                            }
                        }
                    }
                    callbackRef = cb
                    controller.registerCallback(cb)

                    cont.invokeOnCancellation {
                        cleanup()
                    }

                    // Fire primary command
                    command(controller)

                    // Some apps (including AntennaPod when cold-started) load the media item
                    // into the player/queue and wait for an explicit play() nudge before starting.
                    if (cont.isActive) {
                        val nudgeScope = kotlinx.coroutines.CoroutineScope(Dispatchers.Main)
                        nudgeJob = nudgeScope.launch {
                            delay(1500L)
                            val cur = controller.playbackState?.state
                            if (cont.isActive &&
                                cur != PlaybackStateCompat.STATE_PLAYING &&
                                cur != PlaybackStateCompat.STATE_BUFFERING &&
                                cur != PlaybackStateCompat.STATE_ERROR
                            ) {
                                runCatching { controller.transportControls.play() }
                            }
                        }
                    }
                }
            }

            if (confirmed != null) {
                // Keep service bound a tiny moment longer so startForeground() settles cleanly
                delay(250L)
                confirmed
            } else {
                // Command was dispatched; if the player didn't report an error, check current state
                val finalState = controller.playbackState?.state
                if (finalState == PlaybackStateCompat.STATE_ERROR) {
                    val errMsg = controller.playbackState?.errorMessage?.toString()
                        ?: "App could not start playback."
                    Result.failure(IllegalStateException(errMsg))
                } else if (finalState == PlaybackStateCompat.STATE_PLAYING ||
                    finalState == PlaybackStateCompat.STATE_BUFFERING
                ) {
                    Result.success(Unit)
                } else {
                    Result.failure(
                        IllegalStateException("App didn't confirm playback. Make sure it's downloaded or try opening the app once.")
                    )
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun <T> connectAndUseBrowserWithFallback(
        candidates: List<ComponentName>,
        rootHints: Bundle,
        action: suspend (MediaBrowserCompat) -> Result<T>
    ): Result<T> {
        val perCandidateTimeout = if (candidates.size > 1) CONNECT_FALLBACK_TIMEOUT_MS else CONNECT_TIMEOUT_MS
        var lastError: Throwable? = null

        for (component in candidates) {
            val attempts = if (!rootHints.isEmpty) listOf(rootHints, Bundle()) else listOf(rootHints)
            for (hints in attempts) {
                val outcome = tryConnect(component, hints, perCandidateTimeout)
                val browser = outcome.browser
                if (outcome.connected && browser != null) {
                    return try {
                        action(browser)
                    } catch (e: Exception) {
                        if (e is kotlinx.coroutines.CancellationException) throw e
                        Result.failure(e)
                    } finally {
                        runCatching { browser.disconnect() }
                    }
                } else {
                    runCatching { browser?.disconnect() }
                    lastError = outcome.error
                }
            }
        }

        val pkg = candidates.firstOrNull()?.packageName ?: "media app"
        return Result.failure(
            lastError ?: IllegalStateException(
                "Could not connect to $pkg. Open the app once and ensure Android Auto browsing is allowed."
            )
        )
    }

    private data class ConnectAttempt(
        val connected: Boolean,
        val browser: MediaBrowserCompat?,
        val error: Throwable? = null
    )

    private suspend fun tryConnect(
        component: ComponentName,
        rootHints: Bundle,
        timeoutMs: Long
    ): ConnectAttempt {
        var browserRef: MediaBrowserCompat? = null
        val connected = withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine { cont ->
                val callback = object : MediaBrowserCompat.ConnectionCallback() {
                    override fun onConnected() {
                        if (cont.isActive) cont.resume(true)
                    }

                    override fun onConnectionFailed() {
                        if (cont.isActive) cont.resume(false)
                    }

                    override fun onConnectionSuspended() {
                        if (cont.isActive) cont.resume(false)
                    }
                }
                val browser = try {
                    MediaBrowserCompat(context, component, callback, rootHints)
                } catch (_: Exception) {
                    if (cont.isActive) cont.resume(false)
                    return@suspendCancellableCoroutine
                }
                browserRef = browser
                cont.invokeOnCancellation {
                    runCatching { browser.disconnect() }
                }
                try {
                    browser.connect()
                } catch (_: Exception) {
                    if (cont.isActive) cont.resume(false)
                }
            }
        } ?: false

        return if (connected && browserRef != null) {
            ConnectAttempt(connected = true, browser = browserRef)
        } else {
            ConnectAttempt(
                connected = false,
                browser = browserRef,
                error = IllegalStateException(
                    "Could not connect to ${component.packageName}. Open the app once and ensure Android Auto browsing is allowed."
                )
            )
        }
    }

    private suspend fun loadChildrenSuspend(
        browser: MediaBrowserCompat,
        parentId: String,
        timeoutMs: Long = LOAD_TIMEOUT_MS
    ): Result<List<BrowseMediaItem>> {
        return withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine { cont ->
                val callback = object : MediaBrowserCompat.SubscriptionCallback() {
                    override fun onChildrenLoaded(
                        parentId: String,
                        children: MutableList<MediaBrowserCompat.MediaItem>
                    ) {
                        runCatching { browser.unsubscribe(parentId, this) }
                        val mapped = children.mapNotNull { item ->
                            val id = item.mediaId ?: return@mapNotNull null
                            val desc = item.description
                            BrowseMediaItem(
                                mediaId = id,
                                title = desc.title?.toString()?.takeIf { it.isNotBlank() } ?: "Untitled",
                                subtitle = desc.subtitle?.toString()?.takeIf { it.isNotBlank() },
                                isBrowsable = item.isBrowsable,
                                isPlayable = item.isPlayable,
                                parentId = parentId
                            )
                        }
                        if (cont.isActive) cont.resume(Result.success(mapped))
                    }

                    override fun onError(parentId: String) {
                        runCatching { browser.unsubscribe(parentId, this) }
                        if (cont.isActive) {
                            cont.resume(Result.failure(IllegalStateException("App declined browse request for $parentId")))
                        }
                    }
                }

                cont.invokeOnCancellation {
                    runCatching { browser.unsubscribe(parentId, callback) }
                }

                try {
                    browser.subscribe(parentId, callback)
                } catch (e: Exception) {
                    if (cont.isActive) cont.resume(Result.failure(e))
                }
            }
        } ?: Result.failure(IllegalStateException("Timed out loading media items"))
    }
}
