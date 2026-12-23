package com.example.service

import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import com.example.DriveCueApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Short-lived foreground service spawned only when a paired car Bluetooth device connects.
 * Waits the user's configured pairing delay, speaks the greeting over Bluetooth audio using
 * the selected system TTS engine, then immediately stops itself to conserve battery.
 */
class DrivePromptService : Service() {

    companion object {
        const val ACTION_SPEAK_GREETING = "com.example.action.SPEAK_GREETING"
        const val ACTION_DISMISS = "com.example.action.DISMISS"
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_DISMISS -> {
                val nm = getSystemService(NotificationManager::class.java)
                nm.cancel(NotificationHelper.NOTIFICATION_TRIGGER_ID)
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_SPEAK_GREETING -> {
                val deviceName = intent.getStringExtra(NotificationHelper.EXTRA_TRIGGER_DEVICE_NAME)
                    ?: "Car Bluetooth"
                val notification = NotificationHelper.buildActiveServiceNotification(
                    this,
                    "Connected to $deviceName"
                )
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    startForeground(
                        NotificationHelper.NOTIFICATION_SERVICE_ID,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                    )
                } else {
                    startForeground(NotificationHelper.NOTIFICATION_SERVICE_ID, notification)
                }

                val app = application as? DriveCueApp
                if (app == null) {
                    stopSelf()
                    return START_NOT_STICKY
                }

                scope.launch {
                    try {
                        val settings = app.preferencesRepository.getSettings()
                        if (settings.connectDelaySeconds > 0) {
                            delay(settings.connectDelaySeconds * 1000L)
                        }
                        val greeting =
                            "Connected to $deviceName. What would you like to listen to? Music, podcasts, or an audiobook?"
                        app.voiceTtsManager.speak(greeting, settings)
                    } finally {
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf(startId)
                    }
                }
            }

            else -> stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
