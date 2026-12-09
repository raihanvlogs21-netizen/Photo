package com.example

import android.content.Context
import com.example.data.CaptureRepository
import com.example.data.local.SettingsRepository
import com.example.data.local.SplitLineDatabase
import com.example.data.remote.CloudSyncRepository
import com.example.engine.AudioGunDetector
import com.example.engine.SlitScanCameraEngine
import com.example.sync.MultiDeviceSyncManager
import com.google.firebase.firestore.FirebaseFirestore

class SplitLineContainer(context: Context) {
    private val appContext = context.applicationContext

    val database: SplitLineDatabase = SplitLineDatabase.getInstance(appContext)
    val firestore: FirebaseFirestore = FirebaseFirestore.getInstance(
        appContext.getString(R.string.firestore_database_id)
    )
    val cloudSyncRepository: CloudSyncRepository = CloudSyncRepository(firestore)
    val captureRepository: CaptureRepository = CaptureRepository(
        appContext,
        database.raceCaptureDao(),
        cloudSyncRepository
    )
    val settingsRepository: SettingsRepository = SettingsRepository(appContext)
    val cameraEngine: SlitScanCameraEngine = SlitScanCameraEngine(appContext)
    val audioGunDetector: AudioGunDetector = AudioGunDetector()
    val syncManager: MultiDeviceSyncManager = MultiDeviceSyncManager(appContext)
}
