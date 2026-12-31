package com.aura.player

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed class SeparationStatus {
    object Idle : SeparationStatus()
    data class Running(val songTitle: String, val percent: Int, val stage: String) : SeparationStatus()
    data class Completed(val songTitle: String, val result: SeparatedTrackResult) : SeparationStatus()
    data class Failed(val songTitle: String, val error: String) : SeparationStatus()
}

class KaraokeSeparationService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var activeJob: Job? = null

    companion object {
        private const val CHANNEL_ID = "auraplayer_karaoke_sep"
        private const val NOTIFICATION_ID = 4401

        const val ACTION_START = "com.aura.player.KARAOKE_SEP_START"
        const val ACTION_CANCEL = "com.aura.player.KARAOKE_SEP_CANCEL"

        const val EXTRA_URI = "extra_uri"
        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_MODEL_ID = "extra_model_id"

        private val _status = MutableStateFlow<SeparationStatus>(SeparationStatus.Idle)
        val status: StateFlow<SeparationStatus> = _status.asStateFlow()

        fun startSeparation(
            context: Context,
            sourceUri: Uri,
            songTitle: String,
            modelId: String = KaraokeModelCatalog.DEFAULT_MODEL_ID
        ) {
            val intent = Intent(context, KaraokeSeparationService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_URI, sourceUri.toString())
                putExtra(EXTRA_TITLE, songTitle)
                putExtra(EXTRA_MODEL_ID, modelId)
            }
            context.startForegroundService(intent)
        }

        fun cancel(context: Context) {
            val intent = Intent(context, KaraokeSeparationService::class.java).apply {
                action = ACTION_CANCEL
            }
            context.startService(intent)
        }

        fun resetStatus() {
            _status.value = SeparationStatus.Idle
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CANCEL -> {
                activeJob?.cancel()
                _status.value = SeparationStatus.Idle
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_START -> {
                val uriStr = intent.getStringExtra(EXTRA_URI) ?: return START_NOT_STICKY
                val title = intent.getStringExtra(EXTRA_TITLE) ?: "Lagu"
                val modelId = intent.getStringExtra(EXTRA_MODEL_ID) ?: KaraokeModelCatalog.DEFAULT_MODEL_ID
                val uri = Uri.parse(uriStr)

                val initialNotif = buildNotification(title, 0, "Menyiapkan mesin AI...")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    startForeground(
                        NOTIFICATION_ID,
                        initialNotif,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                    )
                } else {
                    startForeground(NOTIFICATION_ID, initialNotif)
                }

                activeJob?.cancel()
                activeJob = scope.launch {
                    val modelManager = KaraokeModelManager(this@KaraokeSeparationService)
                    val spec = KaraokeModelCatalog.getById(modelId)

                    val modelFile = if (modelManager.isModelDownloaded(spec)) {
                        modelManager.getModelFile(spec)
                    } else {
                        _status.value = SeparationStatus.Running(title, 0, "Mengunduh mesin AI...")
                        val dl = modelManager.downloadModel(spec) { pct, _, _ ->
                            val msg = "Mengunduh mesin AI (${spec.displayName}): $pct%"
                            _status.value = SeparationStatus.Running(title, pct, msg)
                            updateNotification(title, pct, msg)
                        }
                        dl.getOrElse { err ->
                            _status.value = SeparationStatus.Failed(title, err.message ?: "Gagal mengunduh model")
                            stopForeground(STOP_FOREGROUND_REMOVE)
                            stopSelf()
                            return@launch
                        }
                    }

                    val engine = VocalSeparatorEngine(this@KaraokeSeparationService)
                    val result = engine.separate(
                        sourceUri = uri,
                        songTitle = title,
                        modelFile = modelFile,
                        spec = spec
                    ) { pct, stage ->
                        _status.value = SeparationStatus.Running(title, pct, stage)
                        updateNotification(title, pct, stage)
                    }

                    result.onSuccess { sep ->
                        _status.value = SeparationStatus.Completed(title, sep)
                    }.onFailure { err ->
                        _status.value = SeparationStatus.Failed(title, err.message ?: "Gagal memisahkan vokal")
                    }

                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Pemisah Vokal Karaoke",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Menampilkan progres pemisahan vokal AI di latar belakang."
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun buildNotification(title: String, percent: Int, stage: String): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Karaoke Studio • $title")
            .setContentText(stage)
            .setProgress(100, percent.coerceIn(0, 100), percent == 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
    }

    private fun updateNotification(title: String, percent: Int, stage: String) {
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(NOTIFICATION_ID, buildNotification(title, percent, stage))
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        activeJob?.cancel()
        scope.cancel()
        super.onDestroy()
    }
}
