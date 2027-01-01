package com.hermes.assistant

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.telecom.Call
import android.telecom.TelecomManager
import android.util.Log
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * X23: task-based voice call session — in-call mic feed ko STT engines tak aur
 * TTS wapas call par (VOICE_COMMUNICATION stream) bhejna.
 * Owner order: "sirf task basis par call — random kabhi nahi; Vyom apni (Madara) voice me bole."
 *
 * Notes:
 * - Mic: AudioRecord VOICE_COMMUNICATION (communication device) — call audio loopback (downlink)
 *   Android 10+ par in-call voice capture OSPolicy se restrict hota hai (Android 14 muddy state);
 *   capture try hoga, packet loopback na bane to STT sirf speaker side sunega (loudspeaker).
 * - Speaker: AudioTrack USAGE_VOICE_COMMUNICATION — BT headset set ho to wahiin jayega, warna earpiece routed.
 */
internal object CallSession {
    private const val TAG = "VyomCallSession"

    fun tryAnswer(ctx: Context): Boolean {
        return runCatching {
            val tm = ctx.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager ?: return false
            if (tm.isInCall) {
                val phoneAccount = tm.callCapablePhoneAccounts.firstOrNull() ?: return false
                tm.acceptRingingCall(phoneAccount.handle)
                true
            } else false
        }.getOrDefault(false)
    }

    fun tryEndAll(ctx: Context, dropAudio: Boolean): Boolean {
        val ended = runCatching {
            val im = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return@runCatching false
            val ok = im.mode == AudioManager.MODE_IN_COMMUNICATION || im.mode == AudioManager.MODE_IN_CALL
            if (ok || dropAudio) {
                im.mode = AudioManager.MODE_NORMAL
                im.isSpeakerphoneOn = false
            }
            if (dropAudio) {
                val bt = ctx.getSystemService(Context.BLUETOOTH_SERVICE) as? android.bluetooth.BluetoothManager
                runCatching { bt?.getProfileProxy(ctx, object : android.bluetooth.BluetoothProfile.ServiceListener {
                    override fun onServiceConnected(profile: Int, proxy: android.bluetooth.BluetoothProfile) {
                        runCatching {
                            val method = proxy.javaClass.getMethod("setAudioOn", BluetoothHfpAudioHack::class.java, BluetoothHfpAudioHack::class.java, Boolean::class.javaPrimitiveType)
                            method.invoke(proxy, null, null, false)
                        }
                        runCatching { bt.closeProfileProxy(profile, proxy) }
                    }
                    override fun onServiceDisconnected(profile: Int) {}
                }, android.bluetooth.BluetoothProfile.HEADSET) }
            }
            ok
        }.getOrDefault(false)
        return ended
    }

    // Reflective marker class taaki helper signature match ho (proxy null args ke liye type chahiye)
    class BluetoothHfpAudioHack

    /**
     * In-call mic ko loopback server par bhejna — WAV bytes ko POST karta hai
     * (Vosk/STT wala hissa isey events me feed karega via /call-audio).
     */
    internal fun startMicCapture(ctx: Context, onError: (String) -> Unit = {}) {
        val sampleRate = 16000
        val minBuf = AudioRecord.getMinBufferSize(sampleRate, android.media.AudioFormat.CHANNEL_IN_MONO, android.media.AudioFormat.ENCODING_PCM_16BIT)
        val recorder = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                sampleRate,
                android.media.AudioFormat.CHANNEL_IN_MONO,
                android.media.AudioFormat.ENCODING_PCM_16BIT,
                minBuf.coerceAtLeast(sampleRate)
            )
        } catch (e: Exception) {
            onError("call mic open nahi hua: ${e.message}")
            return
        }
        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            onError("call mic init nahi hua (state=${recorder.state})")
            runCatching { recorder.release() }
            return
        }
        val server = "http://127.0.0.1:8765/call-audio"
        Thread({
            try {
                recorder.startRecording()
                val buffer = ShortArray(1024)
                val byteBuf = ByteBuffer.allocate(buffer.size * 2).order(ByteOrder.nativeOrder())
                while (!Thread.currentThread().isInterrupted) {
                    val read = recorder.read(buffer, 0, buffer.size)
                    if (read <= 0) continue
                    byteBuf.clear()
                    buffer.asShortBuffer().position(0)
                    // manual LE pack (endian-safe)
                    val bytes = ByteArray(read * 2)
                    for (i in 0 until read) {
                        bytes[i * 2] = (buffer[i].toInt() and 0xFF).toByte()
                        bytes[i * 2 + 1] = ((buffer[i].toInt() shr 8) and 0xFF).toByte()
                    }
                    runCatching {
                        val conn = (URL(server).openConnection() as java.net.HttpURLConnection).apply {
                            requestMethod = "POST"
                            doOutput = true
                            connectTimeout = 1500
                            readTimeout = 3000
                        }
                        conn.outputStream.use { it.write(bytes) }
                        conn.responseCode
                        conn.disconnect()
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "mic capture stopped: ${e.message}")
            } finally {
                runCatching { recorder.stop() }
                runCatching { recorder.release() }
            }
        }, "vyom-call-mic").apply { isDaemon = true }.start()
    }

    /**
     * TTS WAV bytes ko call par bolna (USAGE_VOICE_COMMUNICATION track).
     * Caller Supertonic (Madara) se WAV banakar deta hai.
     */
    internal fun speakOnCall(wavBytes: ByteArray, onDone: () -> Unit = {}) {
        Thread({
            try {
                val parsed = parseWav(wavBytes)
                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    .setAudioFormat(
                        android.media.AudioFormat.Builder()
                            .setSampleRate(parsed.sampleRate)
                            .setChannelMask(android.media.AudioFormat.CHANNEL_OUT_MONO)
                            .setEncoding(android.media.AudioFormat.ENCODING_PCM_16BIT)
                            .build()
                    )
                    .setBufferSizeInBytes(parsed.pcm.size.coerceAtLeast(4096))
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()
                track.write(parsed.pcm, 0, parsed.pcm.size)
                track.setVolume(AudioTrack.getMaxVolume())
                track.play()
                val durationMs = parsed.pcm.size * 1000L / (parsed.sampleRate * 2L)
                Thread.sleep(durationMs.coerceIn(200L, 120_000L))
                runCatching { track.stop() }
                runCatching { track.release() }
            } catch (e: Exception) {
                Log.w(TAG, "speakOnCall failed: ${e.message}")
            } finally {
                onDone()
            }
        }, "vyom-call-speak").apply { isDaemon = true }.start()
    }

    private data class WavPcm(val sampleRate: Int, val pcm: ByteArray)

    private fun parseWav(bytes: ByteArray): WavPcm {
        fun u32(off: Int) = (bytes[off].toInt() and 0xFF) or ((bytes[off + 1].toInt() and 0xFF) shl 8) or
            ((bytes[off + 2].toInt() and 0xFF) shl 16) or ((bytes[off + 3].toInt() and 0xFF) shl 24)
        fun u16(off: Int) = (bytes[off].toInt() and 0xFF) or ((bytes[off + 1].toInt() and 0xFF) shl 8)
        require(bytes.size > 44 && String(bytes, 0, 4) == "RIFF") { "not-wav" }
        val sampleRate = u32(24)
        var off = 12
        while (off + 8 <= bytes.size) {
            val id = String(bytes, off, 4)
            val size = u32(off + 4)
            if (id == "data") {
                return WavPcm(sampleRate, bytes.copyOfRange(off + 8, off + 8 + size))
            }
            off += 8 + size + (size % 2)
        }
        return WavPcm(sampleRate, bytes.copyOfRange(44, bytes.size))
    }
}
