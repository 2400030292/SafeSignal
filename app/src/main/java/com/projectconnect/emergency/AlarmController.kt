package com.projectconnect.emergency

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.VibrationEffect
import android.os.Vibrator
import kotlinx.coroutines.flow.MutableStateFlow

data class AlertInfo(val id: String, val title: String, val body: String, val urgent: Boolean)

/** Alert currently shown / ringing on this phone. */
object AlertState {
    val current = MutableStateFlow<AlertInfo?>(null)
    val alarmActive = MutableStateFlow(false)
    @Volatile var stopRequested = false
}

/** Loud alarm + vibration + camera flash (the "severe weather alert" effect). */
class AlarmController(private val ctx: Context) {
    private var player: MediaPlayer? = null
    private var torchId: String? = null
    private var torchOn = false
    private var oldVolume = -1

    private val camera get() = ctx.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private val audio get() = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    fun start() {
        try {
            oldVolume = audio.getStreamVolume(AudioManager.STREAM_ALARM)
            audio.setStreamVolume(AudioManager.STREAM_ALARM, audio.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0)
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            player = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
                )
                setDataSource(ctx, uri)
                isLooping = true
                prepare()
                start()
            }
        } catch (_: Exception) { }

        try {
            val v = ctx.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            v.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 700, 300, 700, 300, 1200, 500), 0))
        } catch (_: Exception) { }

        try {
            torchId = camera.cameraIdList.firstOrNull {
                camera.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
        } catch (_: Exception) { }
    }

    /** Call every ~400 ms to blink the torch. */
    fun toggleTorch() {
        val id = torchId ?: return
        try {
            torchOn = !torchOn
            camera.setTorchMode(id, torchOn)
        } catch (_: Exception) { }
    }

    fun stop() {
        try { player?.stop(); player?.release() } catch (_: Exception) { }
        player = null
        try { (ctx.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator).cancel() } catch (_: Exception) { }
        try { torchId?.let { camera.setTorchMode(it, false) } } catch (_: Exception) { }
        try { if (oldVolume >= 0) audio.setStreamVolume(AudioManager.STREAM_ALARM, oldVolume, 0) } catch (_: Exception) { }
    }
}
