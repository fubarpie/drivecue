package com.example.service

import android.annotation.SuppressLint
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import com.example.DriveCueApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Zero-polling, event-driven BroadcastReceiver triggered strictly by Android's
 * Bluetooth stack when a paired car audio device connects. Uses minimal battery.
 */
class BluetoothTriggerReceiver : BroadcastReceiver() {

    @SuppressLint("MissingPermission")
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val device: BluetoothDevice = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
        } ?: return

        if (action == BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED) {
            val state = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1)
            if (state != BluetoothProfile.STATE_CONNECTED) return
        } else if (action != BluetoothDevice.ACTION_ACL_CONNECTED) {
            return
        }

        val app = context.applicationContext as? DriveCueApp ?: return
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val settings = app.preferencesRepository.getSettings()
                if (!settings.autoTriggerEnabled) return@launch
                if (!settings.selectedCarAddresses.contains(device.address)) return@launch

                val now = System.currentTimeMillis()
                val cooldownMs = settings.cooldownMinutes * 60_000L
                if (now - settings.lastTriggerTimestampMs < cooldownMs) return@launch

                app.preferencesRepository.recordTriggerTimestamp(now)

                val deviceName = settings.selectedCarNames[device.address]
                    ?: runCatching { device.name }.getOrNull()
                    ?: "Car Bluetooth"

                // Always post a crisp interactive notification so the user can jump in
                // even under Android 14+ background activity launch restrictions.
                NotificationHelper.showCarConnectedNotification(context, deviceName)

                // Speak the initial TTS prompt via a short-lived foreground service
                // that immediately self-stops once completed.
                val serviceIntent = Intent(context, DrivePromptService::class.java).apply {
                    this.action = DrivePromptService.ACTION_SPEAK_GREETING
                    putExtra(NotificationHelper.EXTRA_TRIGGER_DEVICE_NAME, deviceName)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    runCatching { context.startForegroundService(serviceIntent) }
                } else {
                    runCatching { context.startService(serviceIntent) }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
