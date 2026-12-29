package com.hermes.assistant

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import kotlin.concurrent.thread

/**
 * N2 always-on assistant: persistent microphone foreground service running a
 * local Vosk wake-word loop ("Hey Vyom"). No audio leaves the device during
 * the wake phase; on a hit it hands off to the voice pipeline through
 * [VyomWakeGate.listener]. Respects the STOP CONTROL kill switch (polls the
 * same audit pref, read-only) and pauses while Vyom is speaking.
 */
class VyomWakeService : Service() {
    @Volatile private var running = false
    private var wakeThread: Thread? = null
    private var stt: VoskOfflineStt? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL_ID, "Vyom always-on", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Shown while Vyom listens for the wake word"
                setShowBadge(false)
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_OFF) {
            // Owner turned it off from the notification — persist and wind down.
            getSharedPreferences("vyom_settings", MODE_PRIVATE).edit().putBoolean("wake_always_on", false).apply()
            running = false
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        startWakeForeground()
        if (!running) startWake()
        return START_STICKY
    }

    private fun startWakeForeground() {
        val offIntent = PendingIntent.getService(
            this, 741, Intent(this, VyomWakeService::class.java).setAction(ACTION_OFF),
            PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0
        )
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        val notification = builder.setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Vyom · always listening")
            .setContentText("Say \"Hey Vyom\" to talk · local wake word")
            .addAction(Notification.Action.Builder(null, "Turn off", offIntent).build())
            .setOngoing(true).build()
        startForeground(NOTIFICATION_ID, notification)
    }

    private fun startWake() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            stopSelf()
            return
        }
        running = true
        wakeThread = thread(name = "vyom-wake") {
            try {
                val vosk = VoskOfflineStt(applicationContext)
                stt = vosk
                val prepared = vosk.prepare { }
                if (!prepared || !running) {
                    Handler(Looper.getMainLooper()).post {
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    }
                    return@thread
                }
                val sampleRate = 16_000
                val minBuffer = AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
                if (minBuffer <= 0) {
                    Handler(Looper.getMainLooper()).post {
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    }
                    return@thread
                }
                val audio = AudioRecord(
                    MediaRecorder.AudioSource.VOICE_COMMUNICATION, sampleRate,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuffer, 3200)
                )
                var echoCanceler: AcousticEchoCanceler? = null
                var noiseSuppressor: NoiseSuppressor? = null
                var automaticGainControl: AutomaticGainControl? = null
                try {
                    if (AcousticEchoCanceler.isAvailable()) echoCanceler = AcousticEchoCanceler.create(audio.audioSessionId)?.apply { enabled = true }
                    // X11: sirf AEC — AGC/NS wake word ("Vyom") ko kha jate the, miss hota tha
                    audio.startRecording()
                    val buffer = ShortArray(1600) // 100 ms PCM frames
                    val controlPrefs = getSharedPreferences("vyom_control_audit", MODE_PRIVATE)
                    while (running && audio.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                        // STOP CONTROL is absolute: kill switch stops the wake loop immediately.
                        if (controlPrefs.getBoolean("kill_switch", false)) {
                            getSharedPreferences("vyom_settings", MODE_PRIVATE).edit().putBoolean("wake_always_on", false).apply()
                            break
                        }
                        val count = audio.read(buffer, 0, buffer.size)
                        if (count <= 0) continue
                        val result = vosk.accept(buffer, count) ?: continue
                        val isPartial = result.startsWith("~")
                        val body = result.removePrefix("~")
                        if (VyomWakeGate.tryFire(body, System.currentTimeMillis(), isPartial)) {
                            Handler(Looper.getMainLooper()).post {
                                // X11: app band ho to bridge se seedha voice session — app khule bina
                                if (VyomWakeGate.activityAlive) {
                                    VyomWakeGate.listener?.invoke()
                                } else {
                                    runCatching {
                                        val bridge = Intent(applicationContext, VoiceBridgeActivity::class.java).apply {
                                            flags = Intent.FLAG_ACTIVITY_NEW_TASK
                                            putExtra("vyom_bridge_mode", "voice")
                                        }
                                        startActivity(bridge)
                                    }
                                }
                            }
                        }
                    }
                } finally {
                    try { audio.release() } catch (_: Exception) {}
                    try { echoCanceler?.release() } catch (_: Exception) {}
                    try { noiseSuppressor?.release() } catch (_: Exception) {}
                    try { automaticGainControl?.release() } catch (_: Exception) {}
                }
            } catch (_: Exception) {
                // fall through to cleanup below
            } finally {
                running = false
                try { stt?.close() } catch (_: Exception) {}
                stt = null
                Handler(Looper.getMainLooper()).post {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
        }
    }

    override fun onDestroy() {
        running = false
        super.onDestroy()
    }

    companion object {
        const val ACTION_OFF = "com.hermes.assistant.WAKE_OFF"
        private const val CHANNEL_ID = "vyom_wake"
        private const val NOTIFICATION_ID = 7410
    }
}
