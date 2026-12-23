package com.example.media

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.support.v4.media.MediaBrowserCompat
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaControllerCompat
import android.support.v4.media.session.PlaybackStateCompat
import com.example.data.model.ActivePlaybackState
import com.example.data.model.MediaCategory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Maintains a single, lightweight MediaBrowserCompat + MediaControllerCompat connection to the
 * media app the user selected in DriveCue, surfacing real-time metadata and transport controls
 * (play/pause, skip, seek back/forward, open app) directly inside the app.
 */
class MediaPlaybackController(
    private val context: Context,
    private val mediaBrowserRepository: MediaBrowserRepository
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _playbackState = MutableStateFlow(ActivePlaybackState())
    val playbackState: StateFlow<ActivePlaybackState> = _playbackState.asStateFlow()

    private var activeBrowser: MediaBrowserCompat? = null
    private var activeController: MediaControllerCompat? = null

    private val controllerCallback = object : MediaControllerCompat.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackStateCompat?) {
            val s = state ?: return
            _playbackState.update {
                it.copy(
                    isPlaying = s.state == PlaybackStateCompat.STATE_PLAYING,
                    isBuffering = s.state == PlaybackStateCompat.STATE_BUFFERING,
                    positionMs = s.position.coerceAtLeast(0L)
                )
            }
        }

        override fun onMetadataChanged(metadata: MediaMetadataCompat?) {
            val md = metadata ?: return
            val title = md.description.title?.toString()?.takeIf { it.isNotBlank() }
                ?: md.getString(MediaMetadataCompat.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() }
            val subtitle = md.description.subtitle?.toString()?.takeIf { it.isNotBlank() }
                ?: md.getString(MediaMetadataCompat.METADATA_KEY_ARTIST)?.takeIf { it.isNotBlank() }
                ?: md.getString(MediaMetadataCompat.METADATA_KEY_ALBUM)?.takeIf { it.isNotBlank() }
            val duration = md.getLong(MediaMetadataCompat.METADATA_KEY_DURATION).coerceAtLeast(0L)

            _playbackState.update { cur ->
                cur.copy(
                    title = title ?: cur.title,
                    subtitle = subtitle ?: cur.subtitle,
                    durationMs = if (duration > 0L) duration else cur.durationMs
                )
            }
        }

        override fun onSessionDestroyed() {
            detach()
        }
    }

    fun attach(
        packageName: String,
        serviceClassName: String,
        appLabel: String,
        category: MediaCategory,
        initialTitle: String
    ) {
        scope.launch {
            val component: ComponentName = mediaBrowserRepository.resolveServiceComponent(
                packageName,
                serviceClassName
            ) ?: return@launch

            detach()

            _playbackState.value = ActivePlaybackState(
                isConnected = true,
                packageName = packageName,
                serviceClassName = serviceClassName,
                appLabel = appLabel,
                category = category,
                title = initialTitle,
                subtitle = appLabel,
                isPlaying = true
            )

            val connectionCallback = object : MediaBrowserCompat.ConnectionCallback() {
                override fun onConnected() {
                    val browser = activeBrowser ?: return
                    runCatching {
                        val controller = MediaControllerCompat(context, browser.sessionToken)
                        activeController = controller
                        controller.registerCallback(controllerCallback)
                        controllerCallback.onMetadataChanged(controller.metadata)
                        controllerCallback.onPlaybackStateChanged(controller.playbackState)
                    }
                }

                override fun onConnectionFailed() {
                    // Keep the mini card showing the chosen item + Open App button cleanly
                    _playbackState.update { it.copy(isPlaying = false, isBuffering = false) }
                }

                override fun onConnectionSuspended() {
                    _playbackState.update { it.copy(isPlaying = false, isBuffering = false) }
                }
            }

            runCatching {
                val browser = MediaBrowserCompat(context, component, connectionCallback, Bundle())
                activeBrowser = browser
                browser.connect()
            }
        }
    }

    fun togglePlayPause() {
        val controller = activeController ?: run {
            val cur = _playbackState.value
            if (cur.packageName.isNotBlank()) {
                attach(cur.packageName, cur.serviceClassName, cur.appLabel, cur.category, cur.title)
            }
            return
        }
        val state = controller.playbackState?.state
        runCatching {
            if (state == PlaybackStateCompat.STATE_PLAYING ||
                state == PlaybackStateCompat.STATE_BUFFERING
            ) {
                controller.transportControls.pause()
            } else {
                controller.transportControls.play()
            }
        }
    }

    fun skipNext() {
        runCatching { activeController?.transportControls?.skipToNext() }
    }

    fun skipPrevious() {
        runCatching { activeController?.transportControls?.skipToPrevious() }
    }

    fun seekBy(deltaMs: Long) {
        val controller = activeController ?: return
        val current = controller.playbackState?.position ?: _playbackState.value.positionMs
        val duration = _playbackState.value.durationMs
        val target = if (duration > 0L) {
            (current + deltaMs).coerceIn(0L, duration)
        } else {
            (current + deltaMs).coerceAtLeast(0L)
        }
        runCatching { controller.transportControls.seekTo(target) }
    }

    fun openActiveApp(): Boolean {
        val pkg = _playbackState.value.packageName
        if (pkg.isBlank()) return false
        return openMediaApp(pkg)
    }

    fun openMediaApp(packageName: String): Boolean {
        if (packageName.isBlank()) return false
        val launchIntent = context.packageManager.getLaunchIntentForPackage(packageName) ?: return false
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        return runCatching {
            context.startActivity(launchIntent)
            true
        }.getOrDefault(false)
    }

    fun stopAndDisconnect() {
        runCatching { activeController?.transportControls?.stop() }
        detach()
    }

    /**
     * Releases the underlying MediaBrowserCompat connection if currently bound to [packageName]
     * without clearing the mini-player UI card, preventing duplicate simultaneous client
     * connections to services like Plexamp or AntennaPod during browse/play commands.
     */
    fun disconnectIfPackage(packageName: String) {
        if (packageName.isBlank()) return
        if (_playbackState.value.packageName == packageName) {
            activeController?.let { runCatching { it.unregisterCallback(controllerCallback) } }
            activeController = null
            activeBrowser?.let { runCatching { it.disconnect() } }
            activeBrowser = null
        }
    }

    fun detach() {
        activeController?.let { runCatching { it.unregisterCallback(controllerCallback) } }
        activeController = null
        activeBrowser?.let { runCatching { it.disconnect() } }
        activeBrowser = null
        _playbackState.value = ActivePlaybackState()
    }
}
