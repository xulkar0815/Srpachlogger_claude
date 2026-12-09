package de.sprachki.app.processing

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import de.sprachki.app.SprachkiApp
import de.sprachki.app.data.ProcessingStatus
import de.sprachki.core.AssemblyAiTranscriber
import de.sprachki.core.ConversationAnalyzer
import de.sprachki.core.Transcript
import java.io.File
import java.util.concurrent.TimeUnit

/** Lädt eine Aufnahme zur Transkription hoch und lässt sie anschließend von Claude auswerten. */
class ProcessRecordingWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as SprachkiApp
        val repo = app.repository
        val id = inputData.getLong(KEY_ID, -1)
        val recording = repo.get(id) ?: return Result.failure()
        val settings = app.settings.current

        if (!settings.isComplete) {
            repo.setStatus(id, ProcessingStatus.ERROR, "Bitte zuerst beide API-Schlüssel in den Einstellungen eintragen.")
            return Result.failure()
        }

        return try {
            // Ein vorhandenes Transkript wird wiederverwendet, dann wird nur neu ausgewertet.
            val dialog = recording.transcript ?: run {
                repo.setStatus(id, ProcessingStatus.TRANSCRIBING, "Wird transkribiert")
                val transcriber = AssemblyAiTranscriber(settings.assemblyAiKey, euRegion = settings.euRegion)
                val transcript = transcriber.transcribe(File(recording.filePath))
                transcript.toDialog().also { text ->
                    repo.update(repo.get(id)!!.copy(transcript = text))
                }
            }

            repo.setStatus(id, ProcessingStatus.ANALYZING, "Claude wertet aus")
            val analysis = ConversationAnalyzer(settings.anthropicKey, settings.claudeModel)
                .analyze(Transcript(text = dialog, utterances = emptyList()))

            repo.update(repo.get(id)!!.copy(analysis = analysis, status = ProcessingStatus.DONE, statusMessage = null))
            Result.success()
        } catch (e: Exception) {
            repo.setStatus(id, ProcessingStatus.ERROR, e.message ?: e.javaClass.simpleName)
            Result.failure()
        }
    }

    companion object {
        private const val KEY_ID = "recording_id"

        suspend fun enqueue(app: SprachkiApp, recordingId: Long) {
            app.repository.setStatus(recordingId, ProcessingStatus.QUEUED, "Wartet auf Netzwerk")
            val request = OneTimeWorkRequestBuilder<ProcessRecordingWorker>()
                .setInputData(workDataOf(KEY_ID to recordingId))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(app)
                .enqueueUniqueWork("process_$recordingId", ExistingWorkPolicy.REPLACE, request)
        }
    }
}
