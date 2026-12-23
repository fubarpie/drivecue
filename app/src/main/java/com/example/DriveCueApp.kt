package com.example

import android.app.Application
import com.example.bluetooth.BluetoothDeviceRepository
import com.example.data.local.AppDatabase
import com.example.data.local.PreferencesRepository
import com.example.media.MediaBrowserRepository
import com.example.media.MediaPlaybackController
import com.example.service.NotificationHelper
import com.example.voice.DriveSessionController
import com.example.voice.VoiceTtsManager

class DriveCueApp : Application() {

    lateinit var preferencesRepository: PreferencesRepository
        private set
    lateinit var database: AppDatabase
        private set
    lateinit var mediaBrowserRepository: MediaBrowserRepository
        private set
    lateinit var mediaPlaybackController: MediaPlaybackController
        private set
    lateinit var bluetoothDeviceRepository: BluetoothDeviceRepository
        private set
    lateinit var voiceTtsManager: VoiceTtsManager
        private set
    lateinit var driveSessionController: DriveSessionController
        private set

    override fun onCreate() {
        super.onCreate()
        NotificationHelper.ensureChannel(this)

        preferencesRepository = PreferencesRepository(this)
        database = AppDatabase.getInstance(this)
        mediaBrowserRepository = MediaBrowserRepository(this)
        mediaPlaybackController = MediaPlaybackController(this, mediaBrowserRepository)
        bluetoothDeviceRepository = BluetoothDeviceRepository(this)
        voiceTtsManager = VoiceTtsManager(this)
        driveSessionController = DriveSessionController(
            context = this,
            preferencesRepository = preferencesRepository,
            mediaBrowserRepository = mediaBrowserRepository,
            mediaPlaybackController = mediaPlaybackController,
            voiceTtsManager = voiceTtsManager,
            driveLogDao = database.driveLogDao(),
            mediaHistoryDao = database.mediaHistoryDao()
        )
    }

    override fun onTerminate() {
        mediaPlaybackController.detach()
        voiceTtsManager.release()
        super.onTerminate()
    }
}
