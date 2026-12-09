package de.sprachki.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import de.sprachki.app.data.AppDatabase
import de.sprachki.app.data.RecordingRepository
import de.sprachki.app.settings.SettingsStore

class SprachkiApp : Application() {

    lateinit var repository: RecordingRepository
        private set
    lateinit var settings: SettingsStore
        private set

    override fun onCreate() {
        super.onCreate()
        repository = RecordingRepository(AppDatabase.create(this).recordingDao(), filesDir)
        settings = SettingsStore(this)
        createNotificationChannel()
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_RECORDING,
            "Laufende Aufnahme",
            NotificationManager.IMPORTANCE_LOW,
        ).apply { description = "Zeigt an, solange ein Gespräch aufgenommen wird." }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    companion object {
        const val CHANNEL_RECORDING = "recording"
    }
}
