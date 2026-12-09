package de.sprachki.app.recording

import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import de.sprachki.app.MainActivity
import de.sprachki.app.SprachkiApp
import de.sprachki.app.data.Recording
import de.sprachki.app.processing.ProcessRecordingWorker
import de.sprachki.core.GeminiAnalyzer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

sealed interface RecorderState {
    data object Idle : RecorderState
    data class Recording(val startedElapsed: Long, val inputLabel: String) : RecorderState
    data class Failed(val message: String) : RecorderState
}

/**
 * Foreground-Service für die Aufnahme. Läuft weiter, wenn der Bildschirm aus ist oder die App
 * im Hintergrund ist, und zeigt dabei eine dauerhafte Benachrichtigung.
 */
class RecordingService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var recorder: MediaRecorder? = null
    private var liveSession: LiveSession? = null
    private var outputFile: File? = null
    private var input: AudioInput = AudioInputs.PHONE
    private var startedAt: Long = 0
    private var startedElapsed: Long = 0
    private var usedBluetooth = false

    private val audioManager by lazy { getSystemService(AudioManager::class.java) }
    private val app get() = application as SprachkiApp

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val deviceId = intent.getIntExtra(EXTRA_DEVICE_ID, NO_DEVICE).takeIf { it != NO_DEVICE }
                val label = intent.getStringExtra(EXTRA_LABEL) ?: AudioInputs.PHONE.label
                start(AudioInput(deviceId, label, isBluetooth = intent.getBooleanExtra(EXTRA_BLUETOOTH, false)))
            }
            ACTION_STOP -> stop()
        }
        return START_NOT_STICKY
    }

    private fun start(selected: AudioInput) {
        if (recorder != null || liveSession != null) return
        input = selected
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            buildNotification(selected.label),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0,
        )
        scope.launch {
            try {
                val device = AudioInputs.find(this@RecordingService, selected.deviceId)
                if (selected.isBluetooth && device != null) routeToBluetooth(device)
                val settings = app.settings.current
                if (settings.liveMode && settings.liveAvailable) {
                    val file = File(app.repository.recordingsDir, "aufnahme_${fileStamp()}.wav")
                    outputFile = file
                    liveSession = LiveSession(
                        scope = scope,
                        geminiKey = settings.geminiKey,
                        analysisModel = GeminiAnalyzer.LITE_MODEL,
                        output = file,
                        useVoiceCommunication = selected.isBluetooth,
                        device = device,
                    ).also { it.start() }
                } else {
                    startRecorder(device)
                }
                startedAt = System.currentTimeMillis()
                startedElapsed = SystemClock.elapsedRealtime()
                _state.value = RecorderState.Recording(startedElapsed, selected.label)
            } catch (e: Exception) {
                Log.e(TAG, "Aufnahme konnte nicht gestartet werden", e)
                releaseRecorder()
                resetAudioRouting()
                _state.value = RecorderState.Failed(e.message ?: "Aufnahme konnte nicht gestartet werden")
                stopSelf()
            }
        }
    }

    /** Leitet die Aufnahme über das Bluetooth-Headset (SCO bzw. LE Audio). */
    private suspend fun routeToBluetooth(device: AudioDeviceInfo) {
        usedBluetooth = true
        audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // Kommunikationsgerät ist ein Ausgabegerät; passendes Gegenstück zum Mikro suchen.
            val target = audioManager.availableCommunicationDevices.firstOrNull {
                it.type == device.type && it.address == device.address
            } ?: audioManager.availableCommunicationDevices.firstOrNull { it.type == device.type }
            if (target != null) audioManager.setCommunicationDevice(target)
        } else {
            @Suppress("DEPRECATION")
            audioManager.startBluetoothSco()
            @Suppress("DEPRECATION")
            audioManager.isBluetoothScoOn = true
        }
        // SCO-Verbindung braucht einen Moment, bis Audio fließt.
        delay(BLUETOOTH_SETTLE_MS)
    }

    private fun startRecorder(device: AudioDeviceInfo?) {
        val file = File(app.repository.recordingsDir, "aufnahme_${fileStamp()}.aac")
        val mr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(this)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }
        mr.apply {
            setAudioSource(
                // VOICE_RECOGNITION ist auf Spracherkennung abgestimmt (gleichmäßiger Pegel, keine Klangfilter).
                if (input.isBluetooth) MediaRecorder.AudioSource.VOICE_COMMUNICATION else MediaRecorder.AudioSource.VOICE_RECOGNITION,
            )
            // ADTS-AAC wird von AssemblyAI und Gemini direkt verstanden.
            setOutputFormat(MediaRecorder.OutputFormat.AAC_ADTS)
            setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            setAudioChannels(1)
            setAudioSamplingRate(if (input.isBluetooth) 16_000 else 48_000)
            setAudioEncodingBitRate(if (input.isBluetooth) 64_000 else 128_000)
            setOutputFile(file.absolutePath)
            if (device != null) setPreferredDevice(device)
            prepare()
            start()
        }
        recorder = mr
        outputFile = file
    }

    private fun stop() {
        val file = outputFile
        val durationMs = SystemClock.elapsedRealtime() - startedElapsed
        val live = liveSession
        liveSession = null
        val recordedAt = startedAt
        val label = input.label

        scope.launch {
            var liveNotes: String? = null
            val ok = if (live != null) {
                liveNotes = live.stop()
                true
            } else {
                try {
                    recorder?.stop()
                    true
                } catch (e: RuntimeException) {
                    // stop() wirft, wenn keine Daten aufgenommen wurden (z. B. sofort gestoppt).
                    Log.w(TAG, "Aufnahme ohne Daten beendet", e)
                    false
                }
            }
            releaseRecorder()
            resetAudioRouting()

            if (file != null && ok && file.length() > MIN_FILE_BYTES) {
                launch(Dispatchers.IO) {
                    val id = app.repository.insert(
                        Recording(
                            title = "Gespräch vom ${titleFormat.format(Date(recordedAt))}",
                            filePath = file.absolutePath,
                            createdAt = recordedAt,
                            durationMs = durationMs,
                            inputLabel = label,
                            liveNotes = liveNotes,
                        ),
                    )
                    if (app.settings.current.autoProcess && app.settings.current.isComplete) {
                        ProcessRecordingWorker.enqueue(app, id)
                    }
                    finish()
                }
            } else {
                file?.delete()
                finish()
            }
        }
    }

    private fun finish() {
        _state.value = RecorderState.Idle
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun releaseRecorder() {
        recorder?.release()
        recorder = null
        outputFile = null
    }

    private fun resetAudioRouting() {
        if (!usedBluetooth) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            audioManager.clearCommunicationDevice()
        } else {
            @Suppress("DEPRECATION")
            audioManager.isBluetoothScoOn = false
            @Suppress("DEPRECATION")
            audioManager.stopBluetoothSco()
        }
        audioManager.mode = AudioManager.MODE_NORMAL
        usedBluetooth = false
    }

    private fun buildNotification(label: String) =
        NotificationCompat.Builder(this, SprachkiApp.CHANNEL_RECORDING)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Aufnahme läuft")
            .setContentText(label)
            .setOngoing(true)
            .setContentIntent(
                PendingIntent.getActivity(
                    this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
                ),
            )
            .addAction(
                0,
                "Stoppen",
                PendingIntent.getService(
                    this, 1, Intent(this, RecordingService::class.java).setAction(ACTION_STOP),
                    PendingIntent.FLAG_IMMUTABLE,
                ),
            )
            .build()

    override fun onDestroy() {
        if (recorder != null || liveSession != null) {
            releaseRecorder()
            resetAudioRouting()
            _state.value = RecorderState.Idle
        }
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "RecordingService"
        private const val NOTIFICATION_ID = 1
        private const val ACTION_START = "de.sprachki.app.START"
        private const val ACTION_STOP = "de.sprachki.app.STOP"
        private const val EXTRA_DEVICE_ID = "device_id"
        private const val EXTRA_LABEL = "label"
        private const val EXTRA_BLUETOOTH = "bluetooth"
        private const val NO_DEVICE = Int.MIN_VALUE
        private const val BLUETOOTH_SETTLE_MS = 1_500L
        private const val MIN_FILE_BYTES = 1_000L

        private val titleFormat = SimpleDateFormat("dd.MM.yyyy, HH:mm", Locale.GERMANY)
        private fun fileStamp() = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())

        private val _state = MutableStateFlow<RecorderState>(RecorderState.Idle)
        val state: StateFlow<RecorderState> = _state.asStateFlow()

        fun start(context: Context, input: AudioInput) {
            val intent = Intent(context, RecordingService::class.java)
                .setAction(ACTION_START)
                .putExtra(EXTRA_DEVICE_ID, input.deviceId ?: NO_DEVICE)
                .putExtra(EXTRA_LABEL, input.label)
                .putExtra(EXTRA_BLUETOOTH, input.isBluetooth)
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            context.startService(Intent(context, RecordingService::class.java).setAction(ACTION_STOP))
        }
    }
}
