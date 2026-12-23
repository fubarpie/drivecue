package com.example.media

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.support.v4.media.MediaBrowserCompat
import android.support.v4.media.session.MediaControllerCompat
import androidx.media.MediaBrowserServiceCompat
import com.example.data.model.BrowseMediaItem
import com.example.data.model.CategorySlotConfig
import com.example.data.model.DiscoveredMediaApp
import com.example.data.model.MediaCategory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

data class SmartBrowseResult(
    val folderTitle: String,
    val items: List<BrowseMediaItem>,
    val isPlayableFolder: Boolean = false
)

enum class PodcastBrowseMode {
    RESUME_QUEUE,
    RECENT_EPISODES,
    SHOWS
}

/**
 * Integrates with external media apps using Android's MediaBrowserServiceCompat API —
 * the exact same protocol Android Auto and Google Maps use to browse and control
 * Plexamp, AntennaPod, Absorb, and other media apps.
 *
 * Connections are short-lived and disconnected immediately after browsing/playing
 * to preserve battery.
 */
class MediaBrowserRepository(private val context: Context) {

    companion object {
        private const val CONNECT_TIMEOUT_MS = 6500L
        private const val LOAD_TIMEOUT_MS = 6000L
        private const val MEDIA3_LIBRARY_ACTION = "androidx.media3.session.MediaLibraryService"
        private const val MEDIA3_SESSION_ACTION = "androidx.media3.session.MediaSessionService"
    }

    /**
     * Discovers all installed apps exposing a MediaBrowserService (targeted via <queries>)
     * and merges them with preset metadata for Plexamp, AntennaPod, and Absorb.
     */
    suspend fun discoverMediaApps(): List<DiscoveredMediaApp> = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val discovered = linkedMapOf<String, DiscoveredMediaApp>()

        val actions = listOf(
            MediaBrowserServiceCompat.SERVICE_INTERFACE to false,
            MEDIA3_LIBRARY_ACTION to true,
            MEDIA3_SESSION_ACTION to true
        )

        for ((action, isMedia3) in actions) {
            val intent = Intent(action)
            val resolveInfos = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentServices(intent, PackageManager.ResolveInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentServices(intent, 0)
            }

            for (info in resolveInfos) {
                val serviceInfo = info.serviceInfo ?: continue
                val pkg = serviceInfo.packageName
                val cls = serviceInfo.name
                val label = runCatching {
                    pm.getApplicationInfo(pkg, 0).loadLabel(pm).toString()
                }.getOrDefault(pkg)

                val presetFor = MediaCategory.entries.firstOrNull {
                    it.presetPackage == pkg || it.fallbackPackage == pkg
                }

                val existing = discovered[pkg]
                if (existing == null || (!existing.isInstalled) || (isMedia3 && !existing.supportsMedia3)) {
                    discovered[pkg] = DiscoveredMediaApp(
                        packageName = pkg,
                        serviceClassName = cls,
                        label = label,
                        isInstalled = true,
                        isPresetFor = presetFor,
                        supportsMedia3 = existing?.supportsMedia3 == true || isMedia3
                    )
                }
            }
        }

        // Also check if preset packages exist even if their service uses a custom filter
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

    suspend fun resolveServiceComponent(
        packageName: String,
        preferredClassName: String
    ): ComponentName? = withContext(Dispatchers.IO) {
        if (preferredClassName.isNotBlank()) {
            return@withContext ComponentName(packageName, preferredClassName)
        }
        val apps = discoverMediaApps()
        val match = apps.firstOrNull { it.packageName == packageName && it.serviceClassName.isNotBlank() }
        match?.let { ComponentName(it.packageName, it.serviceClassName) }
    }

    /**
     * Connects briefly to the target MediaBrowserServiceCompat, loads children of [parentId]
     * (or root when [parentId] is null), then cleanly disconnects.
     */
    suspend fun browseChildren(
        packageName: String,
        serviceClassName: String,
        parentId: String? = null,
        preferSuggested: Boolean = false
    ): Result<List<BrowseMediaItem>> {
        val component = resolveServiceComponent(packageName, serviceClassName)
            ?: return Result.failure(
                IllegalStateException("No Android Auto MediaBrowserService found for $packageName")
            )

        val rootHints = Bundle().apply {
            if (preferSuggested) {
                putBoolean(MediaBrowserServiceCompat.BrowserRoot.EXTRA_SUGGESTED, true)
            }
        }

        return withContext(Dispatchers.Main) {
            withTimeoutOrNull(CONNECT_TIMEOUT_MS + LOAD_TIMEOUT_MS) {
                connectAndUseBrowser(component, rootHints) { browser ->
                    val targetId = parentId ?: browser.root
                    if (targetId.isBlank()) {
                        return@connectAndUseBrowser Result.failure(
                            IllegalStateException("Media app returned an empty browse root")
                        )
                    }
                    loadChildrenSuspend(browser, targetId)
                }
            } ?: Result.failure(IllegalStateException("Timed out connecting to media app"))
        }
    }

    /**
     * Category-aware media tree traversal tailored for Plexamp (music playlists/radios),
     * AntennaPod (resume queue / recent episodes / shows), and Absorb / Audiobookshelf
     * (currently listening audiobooks).
     */
    suspend fun loadSmartOptionsForCategory(
        slot: CategorySlotConfig,
        podcastMode: PodcastBrowseMode = PodcastBrowseMode.RECENT_EPISODES
    ): Result<SmartBrowseResult> {
        val component = resolveServiceComponent(slot.packageName, slot.serviceClassName)
            ?: return Result.failure(
                IllegalStateException("${slot.appLabel} is not exposing a browsable media service on this device.")
            )

        val rootHints = Bundle().apply {
            if (slot.category == MediaCategory.AUDIOBOOKS || podcastMode == PodcastBrowseMode.RESUME_QUEUE) {
                putBoolean(MediaBrowserServiceCompat.BrowserRoot.EXTRA_SUGGESTED, true)
            }
        }

        return withContext(Dispatchers.Main) {
            withTimeoutOrNull(CONNECT_TIMEOUT_MS + LOAD_TIMEOUT_MS * 2) {
                connectAndUseBrowser(component, rootHints) { browser ->
                    // 1. Honor user-pinned folders first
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
                        if (pinnedResult.isSuccess && pinnedResult.getOrDefault(emptyList()).isNotEmpty()) {
                            val title = slot.primaryFolderTitle ?: slot.appLabel
                            return@connectAndUseBrowser Result.success(
                                SmartBrowseResult(title, pinnedResult.getOrThrow())
                            )
                        }
                    }

                    // 2. Load root nodes and smartly locate best child folder per category
                    val rootItemsResult = loadChildrenSuspend(browser, browser.root)
                    val rootItems = rootItemsResult.getOrElse { return@connectAndUseBrowser Result.failure(it) }
                    if (rootItems.isEmpty()) {
                        return@connectAndUseBrowser Result.success(
                            SmartBrowseResult(slot.appLabel, emptyList())
                        )
                    }

                    val keywords = when (slot.category) {
                        MediaCategory.MUSIC -> listOf(
                            "playlist", "station", "radio", "mix", "recent", "favorite", "library"
                        )
                        MediaCategory.PODCASTS -> when (podcastMode) {
                            PodcastBrowseMode.RESUME_QUEUE -> listOf("queue", "continue", "current", "playing", "inbox")
                            PodcastBrowseMode.RECENT_EPISODES -> listOf("episode", "latest", "recent", "new", "inbox", "download")
                            PodcastBrowseMode.SHOWS -> listOf("podcast", "subscription", "show", "feed")
                        }
                        MediaCategory.AUDIOBOOKS -> listOf(
                            "continue", "in progress", "current", "reading", "listening", "recent", "download", "book"
                        )
                    }

                    val bestFolder = rootItems
                        .filter { it.isBrowsable }
                        .maxByOrNull { item ->
                            val hay = "${item.title} ${item.subtitle.orEmpty()}".lowercase()
                            val index = keywords.indexOfFirst { kw -> hay.contains(kw) }
                            if (index >= 0) (keywords.size - index) else 0
                        }

                    val bestScore = bestFolder?.let { item ->
                        val hay = "${item.title} ${item.subtitle.orEmpty()}".lowercase()
                        keywords.count { hay.contains(it) }
                    } ?: 0

                    if (bestFolder != null && bestScore > 0) {
                        val childrenResult = loadChildrenSuspend(browser, bestFolder.mediaId)
                        val children = childrenResult.getOrDefault(emptyList())
                        if (children.isNotEmpty()) {
                            return@connectAndUseBrowser Result.success(
                                SmartBrowseResult(
                                    folderTitle = bestFolder.title,
                                    items = children
                                )
                            )
                        }
                    }

                    Result.success(
                        SmartBrowseResult(
                            folderTitle = "${slot.appLabel} Home",
                            items = rootItems
                        )
                    )
                }
            } ?: Result.failure(IllegalStateException("Timed out browsing ${slot.appLabel}"))
        }
    }

    /**
     * Triggers playback of a specific mediaId via MediaControllerCompat.transportControls —
     * the exact playback mechanism Android Auto uses.
     */
    suspend fun playMediaItem(
        packageName: String,
        serviceClassName: String,
        mediaId: String
    ): Result<Unit> {
        val component = resolveServiceComponent(packageName, serviceClassName)
            ?: return Result.failure(IllegalStateException("Media service not found for $packageName"))

        return withContext(Dispatchers.Main) {
            withTimeoutOrNull(CONNECT_TIMEOUT_MS) {
                connectAndUseBrowser(component, Bundle()) { browser ->
                    try {
                        val controller = MediaControllerCompat(context, browser.sessionToken)
                        controller.transportControls.playFromMediaId(mediaId, null)
                        Result.success(Unit)
                    } catch (e: Exception) {
                        Result.failure(e)
                    }
                }
            } ?: Result.failure(IllegalStateException("Timed out starting playback"))
        }
    }

    /**
     * Sends a simple resume/play command to the target app's active MediaSession.
     */
    suspend fun resumePlayback(
        packageName: String,
        serviceClassName: String
    ): Result<Unit> {
        val component = resolveServiceComponent(packageName, serviceClassName)
            ?: return Result.failure(IllegalStateException("Media service not found for $packageName"))

        return withContext(Dispatchers.Main) {
            withTimeoutOrNull(CONNECT_TIMEOUT_MS) {
                connectAndUseBrowser(component, Bundle()) { browser ->
                    try {
                        val controller = MediaControllerCompat(context, browser.sessionToken)
                        controller.transportControls.play()
                        Result.success(Unit)
                    } catch (e: Exception) {
                        Result.failure(e)
                    }
                }
            } ?: Result.failure(IllegalStateException("Timed out resuming playback"))
        }
    }

    private suspend fun <T> connectAndUseBrowser(
        component: ComponentName,
        rootHints: Bundle,
        action: suspend (MediaBrowserCompat) -> Result<T>
    ): Result<T> {
        var browserRef: MediaBrowserCompat? = null
        val connected = suspendCancellableCoroutine { cont ->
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
            val browser = MediaBrowserCompat(context, component, callback, rootHints)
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

        val browser = browserRef
        if (!connected || browser == null) {
            runCatching { browser?.disconnect() }
            return Result.failure(
                IllegalStateException("Could not connect to ${component.packageName}. Open the app once and ensure Android Auto browsing is allowed.")
            )
        }

        return try {
            action(browser)
        } finally {
            runCatching { browser.disconnect() }
        }
    }

    private suspend fun loadChildrenSuspend(
        browser: MediaBrowserCompat,
        parentId: String
    ): Result<List<BrowseMediaItem>> {
        return withTimeoutOrNull(LOAD_TIMEOUT_MS) {
            suspendCancellableCoroutine { cont ->
                val callback = object : MediaBrowserCompat.SubscriptionCallback() {
                    override fun onChildrenLoaded(
                        parentId: String,
                        children: MutableList<MediaBrowserCompat.MediaItem>
                    ) {
                        browser.unsubscribe(parentId, this)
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
                        browser.unsubscribe(parentId, this)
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
