package tools.apachi.gnssspoofdetector

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/** The alarm's sound (the phone's alarm tone, at alarm volume, looping) and vibration. Main thread only. */
class AlarmPlayer(private val ctx: Context) {
    private var player: MediaPlayer? = null
    private var vibrating = false

    val ringing: Boolean get() = player != null || vibrating

    private val vibrator: Vibrator?
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ctx.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            ctx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }

    fun start(sound: Boolean, vibrate: Boolean) {
        stop()
        if (sound) player = startSound()
        if (vibrate) vibrating = startVibration()
    }

    fun stop() {
        player?.let {
            try {
                it.stop()
            } catch (e: Exception) {
                // already stopped
            }
            it.release()
        }
        player = null
        if (vibrating) {
            try {
                vibrator?.cancel()
            } catch (e: Exception) {
                // nothing to cancel
            }
            vibrating = false
        }
    }

    private fun startSound(): MediaPlayer? {
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        // The phone's alarm tone; a phone without one falls back to its ringtone, then its notification tone.
        val types = listOf(RingtoneManager.TYPE_ALARM, RingtoneManager.TYPE_RINGTONE, RingtoneManager.TYPE_NOTIFICATION)
        for (type in types) {
            val uri = RingtoneManager.getDefaultUri(type) ?: continue
            val p = MediaPlayer()
            try {
                p.setAudioAttributes(attrs)
                p.setDataSource(ctx, uri)
                p.isLooping = true
                p.prepare()
                p.start()
                return p
            } catch (e: Exception) {
                p.release()
            }
        }
        return null
    }

    private fun startVibration(): Boolean {
        val v = vibrator ?: return false
        if (!v.hasVibrator()) return false
        return try {
            val effect = VibrationEffect.createWaveform(longArrayOf(0, 700, 400), 0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                v.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM))
            } else {
                @Suppress("DEPRECATION")
                v.vibrate(effect, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
            }
            true
        } catch (e: Exception) {
            false
        }
    }
}
