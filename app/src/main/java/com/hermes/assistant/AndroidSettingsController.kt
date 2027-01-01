package com.hermes.assistant

import android.app.Activity
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.provider.Settings

/**
 * X24 (owner: "Vyom ko Android ke sare settings aane chahiye, settings change bhi kar sake"):
 * direct-API settings jo screen chhue bina badal jaate hain — isliye agent chal raha ho tab bhi
 * turant kaam karte hain (multi-task). Jo toggle Android app ko direct nahi deta (WiFi/Bluetooth/
 * mobile data), uske liye inline panel khulta hai. Airplane/Dark/Battery-Saver jaise QS-only tile
 * UI-agent task se hote hain (MainActivity.startOrQueueAgentGoal).
 */
internal object AndroidSettingsController {

    // ---------- Volume ----------
    fun adjustVolume(activity: Activity, stream: Int, deltaSteps: Int): String {
        val am = activity.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val max = am.getStreamMaxVolume(stream)
        val cur = am.getStreamVolume(stream)
        val step = maxOf(1, max / 10)
        val requested = (cur + deltaSteps * step).coerceIn(0, max)
        return try {
            am.setStreamVolume(stream, requested, 0)
            val actual = am.getStreamVolume(stream)
            val label = if (stream == AudioManager.STREAM_RING) "Ringtone" else "Media"
            if (actual == requested) {
                val pct = if (max > 0) actual * 100 / max else 0
                "Verified: $label volume $actual/$max ($pct%)."
            } else "Not verified: $label volume $actual/$max reported by Android."
        } catch (e: Exception) {
            "Failed: volume change nahi hua (${e.message})."
        }
    }

    fun setVolumePercent(activity: Activity, stream: Int, percent: Int): String {
        val am = activity.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val max = am.getStreamMaxVolume(stream)
        val requested = (max * percent.coerceIn(0, 100) / 100f).toInt().coerceIn(0, max)
        return try {
            am.setStreamVolume(stream, requested, 0)
            val actual = am.getStreamVolume(stream)
            val label = if (stream == AudioManager.STREAM_RING) "Ringtone" else "Media"
            if (actual == requested) "Verified: $label volume ${percent.coerceIn(0, 100)}% ($actual/$max)."
            else "Not verified: $label volume $actual/$max reported by Android."
        } catch (e: Exception) {
            "Failed: volume change nahi hua (${e.message})."
        }
    }

    fun mute(activity: Activity, stream: Int): String {
        val am = activity.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val prefs = activity.getSharedPreferences("vyom_device_audio", Context.MODE_PRIVATE)
        val cur = am.getStreamVolume(stream)
        if (cur > 0) prefs.edit().putInt("last_nonzero_$stream", cur).apply()
        return try {
            am.setStreamVolume(stream, 0, 0)
            if (am.getStreamVolume(stream) == 0) "Verified: volume mute ho gaya (0)."
            else "Not verified: mute nahi hua, Android $cur bata raha hai."
        } catch (e: Exception) {
            "Failed: mute nahi hua (${e.message})."
        }
    }

    fun unmute(activity: Activity, stream: Int): String {
        val am = activity.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val prefs = activity.getSharedPreferences("vyom_device_audio", Context.MODE_PRIVATE)
        val saved = prefs.getInt("last_nonzero_$stream", 0)
        val max = am.getStreamMaxVolume(stream)
        val target = if (saved > 0) saved else maxOf(1, max / 2)
        return try {
            am.setStreamVolume(stream, target, 0)
            val actual = am.getStreamVolume(stream)
            if (actual > 0) "Verified: volume wapas $actual/$max ho gaya."
            else "Not verified: volume khula nahi."
        } catch (e: Exception) {
            "Failed: volume nahi khula (${e.message})."
        }
    }

    fun setRingerMode(activity: Activity, mode: String): String {
        val am = activity.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val target = when (mode) {
            "silent" -> AudioManager.RINGER_MODE_SILENT
            "vibrate" -> AudioManager.RINGER_MODE_VIBRATE
            else -> AudioManager.RINGER_MODE_NORMAL
        }
        return try {
            am.ringerMode = target
            val actual = am.ringerMode
            val name = when (actual) {
                AudioManager.RINGER_MODE_SILENT -> "Silent"
                AudioManager.RINGER_MODE_VIBRATE -> "Vibrate"
                else -> "Normal (ringtone ON)"
            }
            if (actual == target) "Verified: phone ab $name mode par hai."
            else "Not verified: ringer mode $actual report ho raha hai."
        } catch (e: Exception) {
            "Failed: ringer mode nahi badla (${e.message})."
        }
    }

    // ---------- Brightness / rotate (WRITE_SETTINGS special access) ----------
    private fun openWriteSettingsGrant(activity: Activity): String {
        runCatching {
            activity.startActivity(
                Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + activity.packageName))
            )
        }
        return "Pending permission: Modify system settings screen khola hai — wahan Vyom ko allow karo, phir dobara bolo, main kar dunga."
    }

    fun setBrightnessPercent(activity: Activity, percent: Int): String {
        if (!Settings.System.canWrite(activity)) return openWriteSettingsGrant(activity)
        val p = percent.coerceIn(0, 100)
        val v = (p * 255 / 100).coerceIn(10, 255)
        return try {
            Settings.System.putInt(activity.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
            Settings.System.putInt(activity.contentResolver, Settings.System.SCREEN_BRIGHTNESS, v)
            val actual = Settings.System.getInt(activity.contentResolver, Settings.System.SCREEN_BRIGHTNESS, -1)
            if (actual == v) "Verified: brightness $p% ho gayi."
            else "Not verified: brightness $actual/255 report ho rahi hai."
        } catch (e: Exception) {
            "Failed: brightness nahi badli (${e.message})."
        }
    }

    fun adjustBrightness(activity: Activity, deltaPercent: Int): String {
        if (!Settings.System.canWrite(activity)) return openWriteSettingsGrant(activity)
        val cur = Settings.System.getInt(activity.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128)
        val curPct = cur * 100 / 255
        return setBrightnessPercent(activity, (curPct + deltaPercent).coerceIn(0, 100))
    }

    fun setAutoRotate(activity: Activity, on: Boolean): String {
        if (!Settings.System.canWrite(activity)) return openWriteSettingsGrant(activity)
        return try {
            val ok = Settings.System.putInt(
                activity.contentResolver, Settings.System.ACCELEROMETER_ROTATION, if (on) 1 else 0
            )
            val actual = Settings.System.getInt(activity.contentResolver, Settings.System.ACCELEROMETER_ROTATION, -1)
            if (ok && actual == if (on) 1 else 0) "Verified: auto-rotate ${if (on) "ON" else "OFF"} ho gaya."
            else "Not verified: auto-rotate state $actual hai."
        } catch (e: Exception) {
            "Failed: auto-rotate nahi badla (${e.message})."
        }
    }

    // ---------- Torch ----------
    fun setTorch(activity: Activity, on: Boolean): String {
        return try {
            val cm = activity.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
                ?: return "Failed: camera service nahi mila."
            val id = cm.cameraIdList.firstOrNull { camId ->
                runCatching {
                    cm.getCameraCharacteristics(camId)
                        .get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                }.getOrDefault(false)
            } ?: return "Failed: is phone me torch/flash nahi mila."
            cm.setTorchMode(id, on)
            if (on) "Verified: torch ON ho gaya." else "Verified: torch OFF ho gaya."
        } catch (e: Exception) {
            "Failed: torch ${if (on) "ON" else "OFF"} nahi hua (${e.message})."
        }
    }

    // ---------- DND ----------
    fun setDnd(activity: Activity, on: Boolean): String {
        val nm = activity.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return "Failed: notification service nahi mila."
        if (!nm.isNotificationPolicyAccessGranted) {
            runCatching { activity.startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) }
            return "Pending permission: Do Not Disturb access screen khola hai — wahan Vyom ko allow karo, phir dobara bolo."
        }
        return try {
            nm.setInterruptionFilter(
                if (on) NotificationManager.INTERRUPTION_FILTER_PRIORITY
                else NotificationManager.INTERRUPTION_FILTER_ALL
            )
            val filter = nm.currentInterruptionFilter
            val applied = if (on) filter != NotificationManager.INTERRUPTION_FILTER_ALL
            else filter == NotificationManager.INTERRUPTION_FILTER_ALL
            if (applied) "Verified: Do Not Disturb ${if (on) "ON" else "OFF"} ho gaya."
            else "Not verified: DND state $filter report ho raha hai."
        } catch (e: Exception) {
            "Failed: DND nahi badla (${e.message})."
        }
    }

    // ---------- Panels (WiFi/Bluetooth/mobile data — toggle Android app ko direct nahi deta) ----------
    fun openWifiPanel(activity: Activity): String {
        val opened = try {
            activity.startActivity(Intent("android.settings.panel.WIFI"))
            true
        } catch (e: Exception) {
            runCatching { activity.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS)) }.isSuccess
        }
        return if (opened) "WiFi panel khol diya — wahan ON/OFF toggle dabao. (Android apps ko WiFi seedha ON/OFF karne nahi deta, isliye panel khola hai.)"
        else "Failed: WiFi settings khul nahi payi."
    }

    fun openBluetoothPage(activity: Activity): String {
        val opened = try {
            activity.startActivity(Intent("android.settings.panel.BLUETOOTH"))
            true
        } catch (e: Exception) {
            runCatching { activity.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }.isSuccess
        }
        return if (opened) "Bluetooth settings khol diya — wahan ON/OFF kar lo. (Android apps ko Bluetooth seedha toggle allow nahi karta.)"
        else "Failed: Bluetooth settings khul nahi payi."
    }

    fun openMobileDataPanel(activity: Activity): String {
        val opened = try {
            activity.startActivity(Intent("android.settings.panel.INTERNET_CONNECTIVITY"))
            true
        } catch (e: Exception) {
            runCatching { activity.startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS)) }.isSuccess
        }
        return if (opened) "Mobile data / internet panel khol diya — wahan mobile data ON/OFF kar lo. (Android apps ko data seedha toggle allow nahi karta.)"
        else "Failed: mobile data settings khul nahi payi."
    }
}
