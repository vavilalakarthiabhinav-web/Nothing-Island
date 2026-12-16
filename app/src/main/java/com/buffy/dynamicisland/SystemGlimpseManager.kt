package com.buffy.dynamicisland

import android.content.Context
import android.database.ContentObserver
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log

/** Watches ringer mode, Do Not Disturb and the flashlight. */
class SystemGlimpseManager(
    private val context: Context,
    private val listener: Listener
) {

    interface Listener {
        fun onRingerChanged(mode: Int)
        fun onDoNotDisturb(on: Boolean)
        fun onTorchChanged(enabled: Boolean, cameraId: String?)
    }

    private val handler = Handler(Looper.getMainLooper())
    private var lastRinger = -1
    private var lastZen = -1
    private var started = false

    var torchCameraId: String? = null
        private set
    var torchOn: Boolean = false
        private set

    private val observer = object : ContentObserver(handler) {
        override fun onChange(selfChange: Boolean) = check()
        override fun onChange(selfChange: Boolean, uri: Uri?) = check()
    }

    private val torchCallback = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(id: String, enabled: Boolean) {
            torchCameraId = id
            torchOn = enabled
            listener.onTorchChanged(enabled, id)
        }

        override fun onTorchModeUnavailable(id: String) {
            // Nothing to do.
        }
    }

    fun start() {
        if (started) return
        started = true
        try {
            val resolver = context.contentResolver
            resolver.registerContentObserver(
                Settings.Global.getUriFor("mode_ringer"), false, observer
            )
            resolver.registerContentObserver(
                Settings.Global.getUriFor("zen_mode"), false, observer
            )
            lastRinger = ringerMode()
            lastZen = zenMode()
        } catch (e: Exception) {
            Log.w(TAG, "Observer failed: ${e.message}")
        }
        registerTorch()
    }

    fun stop() {
        if (!started) return
        started = false
        try {
            context.contentResolver.unregisterContentObserver(observer)
        } catch (e: Exception) {
            Log.w(TAG, "Unregister failed: ${e.message}")
        }
        try {
            camera()?.unregisterTorchCallback(torchCallback)
        } catch (e: Exception) {
            Log.w(TAG, "Torch unregister failed: ${e.message}")
        }
    }

    /** Turns the torch off with the exact camera id the system reported. */
    fun turnTorchOff(): Boolean {
        val manager = camera() ?: return false
        val id = torchCameraId ?: manager.cameraIdList.firstOrNull() ?: return false
        return try {
            manager.setTorchMode(id, false)
            true
        } catch (e: Exception) {
            Log.w(TAG, "Torch off failed: ${e.message}")
            false
        }
    }

    fun setRinger(mode: Int): Boolean {
        return try {
            val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            audio.ringerMode = mode
            true
        } catch (e: Exception) {
            Log.w(TAG, "Ringer change failed: ${e.message}")
            false
        }
    }

    private fun check() {
        val ringer = ringerMode()
        if (lastRinger >= 0 && ringer != lastRinger) listener.onRingerChanged(ringer)
        lastRinger = ringer

        val zen = zenMode()
        if (lastZen >= 0 && (zen != 0) != (lastZen != 0)) listener.onDoNotDisturb(zen != 0)
        lastZen = zen
    }

    private fun ringerMode(): Int = try {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        audio.ringerMode
    } catch (e: Exception) {
        -1
    }

    private fun zenMode(): Int = try {
        Settings.Global.getInt(context.contentResolver, "zen_mode", 0)
    } catch (e: Exception) {
        0
    }

    private fun registerTorch() {
        try {
            val manager = camera() ?: return
            torchCameraId = manager.cameraIdList.firstOrNull()
            manager.registerTorchCallback(torchCallback, handler)
        } catch (e: SecurityException) {
            Log.w(TAG, "Camera permission is not allowed")
        } catch (e: Exception) {
            Log.w(TAG, "Torch watch failed: ${e.message}")
        }
    }

    private fun camera(): CameraManager? =
        context.getSystemService(CameraManager::class.java)

    private companion object {
        const val TAG = "Glimpse"
    }
}
