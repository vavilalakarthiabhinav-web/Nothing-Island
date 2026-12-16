package com.buffy.dynamicisland

import android.content.Context
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.media.AudioRecordingConfiguration
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log

/**
 * Camera and microphone privacy dots. Camera use comes from the camera
 * availability callback, microphone use from the audio recording callback.
 */
class PrivacyManager(
    private val context: Context,
    private val listener: (camera: Boolean, mic: Boolean) -> Unit
) {

    private val handler = Handler(Looper.getMainLooper())
    private val busyCameras = HashSet<String>()
    private var cameraInUse = false
    private var micInUse = false
    private var started = false

    private val cameraCallback = object : CameraManager.AvailabilityCallback() {
        override fun onCameraAvailable(cameraId: String) {
            if (busyCameras.remove(cameraId)) update(camera = busyCameras.isNotEmpty())
        }

        override fun onCameraUnavailable(cameraId: String) {
            if (busyCameras.add(cameraId)) update(camera = true)
        }
    }

    private val audioCallback = object : AudioManager.AudioRecordingCallback() {
        override fun onRecordingConfigChanged(configs: MutableList<AudioRecordingConfiguration>) {
            update(mic = configs.isNotEmpty())
        }
    }

    fun start() {
        if (started) return
        started = true
        try {
            camera()?.registerAvailabilityCallback(cameraCallback, handler)
        } catch (e: Exception) {
            Log.w(TAG, "Camera watch failed: ${e.message}")
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                audio()?.registerAudioRecordingCallback(audioCallback, handler)
            } catch (e: Exception) {
                Log.w(TAG, "Mic watch failed: ${e.message}")
            }
        }
    }

    fun stop() {
        if (!started) return
        started = false
        try {
            camera()?.unregisterAvailabilityCallback(cameraCallback)
        } catch (e: Exception) {
            Log.w(TAG, "Camera stop failed: ${e.message}")
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                audio()?.unregisterAudioRecordingCallback(audioCallback)
            } catch (e: Exception) {
                Log.w(TAG, "Mic stop failed: ${e.message}")
            }
        }
        busyCameras.clear()
        cameraInUse = false
        micInUse = false
    }

    fun cameraActive(): Boolean = cameraInUse

    fun micActive(): Boolean = micInUse

    private fun update(camera: Boolean = cameraInUse, mic: Boolean = micInUse) {
        if (cameraInUse == camera && micInUse == mic) return
        cameraInUse = camera
        micInUse = mic
        listener(camera, mic)
    }

    private fun camera(): CameraManager? = context.getSystemService(CameraManager::class.java)

    private fun audio(): AudioManager? =
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    private companion object {
        const val TAG = "Privacy"
    }
}
