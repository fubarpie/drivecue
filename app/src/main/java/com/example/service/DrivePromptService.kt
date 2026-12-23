package com.example.service

import android.Manifest
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.content.ContextCompat
import com.example.DriveCueApp
import com.example.data.model.DialoguePhase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Short-lived foreground service spawned only when a paired car Bluetooth device connects.
 * Runs the ENTIRE multi-turn voice dialogue (pause active audio -> greet -> listen -> browse ->
 * read picks -> listen -> start playback -> release audio focus) even when the device is
 * completely locked with the screen off, then immediately releases its wake lock and stops itself.
 */
class DrivePromptService : Service() {

    companion object {
        const val ACTION_SPEAK_GREETING = "com.example.action.SPEAK_GREETING"
        const val ACTION_DISMISS = "com.example.action.DISMISS"
        const val ACTION_CANCEL_SESSION = "com.example.action.CANCEL_SESSION"
        private const val WAKE_LOCK_TIMEOUT_MS = 180_000L // 3 minutes hard ceiling
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var sessionJob: Job? = null
    private var observerJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_DISMISS -> {
                val nm = getSystemService(NotificationManager::class.java)
                nm.cancel(NotificationHelper.NOTIFICATION_TRIGGER_ID)
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_CANCEL_SESSION -> {
                (application as? DriveCueApp)?.driveSessionController?.cancelSession()
                cleanupAndStop(startId)
                return START_NOT_STICKY
            }

            ACTION_SPEAK_GREETING -> {
                val deviceName = intent.getStringExtra(NotificationHelper.EXTRA_TRIGGER_DEVICE_NAME)
                    ?: "Car Bluetooth"

                val app = application as? DriveCueApp
                if (app == null) {
                    stopSelf(startId)
                    return START_NOT_STICKY
                }

                startForegroundSafely("Connected to $deviceName")
                acquireWakeLock()

                sessionJob?.cancel()
                observerJob?.cancel()

                // Keep the lock-screen notification synced with live voice phase
                observerJob = scope.launch {
                    val nm = getSystemService(NotificationManager::class.java)
                    app.driveSessionController.state.collectLatest { st ->
                        if (!st.isActive) return@collectLatest
                        val text = when (st.phase) {
                            DialoguePhase.WAITING_DELAY -> "Connected to $deviceName · starting..."
                            DialoguePhase.SPEAKING -> st.promptText.take(90)
                            DialoguePhase.LISTENING -> "Listening..."
                            DialoguePhase.BROWSING_APP -> "Checking ${st.activeAppName ?: "media app"}..."
                            DialoguePhase.STARTING_PLAYBACK -> st.statusDetail.ifBlank { "Starting playback..." }
                            DialoguePhase.DONE -> "Playing ${st.launchedItemTitle ?: st.activeAppName.orEmpty()}"
                            DialoguePhase.ERROR -> st.errorMessage ?: "Couldn't complete voice selection"
                            else -> "Connected to $deviceName"
                        }
                        nm.notify(
                            NotificationHelper.NOTIFICATION_SERVICE_ID,
                            NotificationHelper.buildActiveServiceNotification(this@DrivePromptService, text)
                        )
                    }
                }

                sessionJob = scope.launch {
                    try {
                        app.driveSessionController.startSessionAndAwaitCompletion(
                            triggerDeviceName = deviceName,
                            useTestDialogueMode = false,
                            skipDelay = false,
                            autoListenMic = true
                        )
                    } finally {
                        cleanupAndStop(startId)
                    }
                }
            }

            else -> stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    private fun startForegroundSafely(initialStatus: String) {
        val notification = NotificationHelper.buildActiveServiceNotification(this, initialStatus)
        val hasMicPermission = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && hasMicPermission) {
            try {
                startForeground(
                    NotificationHelper.NOTIFICATION_SERVICE_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK or
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                )
                return
            } catch (_: SecurityException) {
                // Android 14+ may block FGS microphone type when started from background;
                // fall back to mediaPlayback so the TTS prompt & SpeechRecognizer still attempt.
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                startForeground(
                    NotificationHelper.NOTIFICATION_SERVICE_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                )
            }
        } else {
            startForeground(NotificationHelper.NOTIFICATION_SERVICE_ID, notification)
        }
    }

    private fun acquireWakeLock() {
        releaseWakeLock()
        val pm = getSystemService(PowerManager::class.java) ?: return
        wakeLock = pm.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "DriveCue:VoiceSessionWakeLock"
        ).apply {
            setReferenceCounted(false)
            acquire(WAKE_LOCK_TIMEOUT_MS)
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            wakeLock?.let { if (it.isHeld) it.release() }
        }
        wakeLock = null
    }

    private fun cleanupAndStop(startId: Int) {
        observerJob?.cancel()
        observerJob = null
        releaseWakeLock()
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        stopSelf(startId)
    }

    override fun onDestroy() {
        sessionJob?.cancel()
        observerJob?.cancel()
        releaseWakeLock()
        scope.cancel()
        super.onDestroy()
    }
}
