package com.buffy.dynamicisland

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Build
import android.util.Log

/** Torch level control for Android 13 and newer. */
object TorchManager {

    private const val TAG = "Torch"

    private var cameraId: String? = null
    private var maxLevel = 1

    /** Reads the strongest torch level once. */
    fun prepare(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val manager = context.getSystemService(CameraManager::class.java) ?: return
        try {
            for (id in manager.cameraIdList) {
                val chars = manager.getCameraCharacteristics(id)
                val flash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) ?: false
                if (!flash) continue
                val level = chars.get(CameraCharacteristics.FLASH_INFO_STRENGTH_MAXIMUM_LEVEL)
                if (level != null && level > maxLevel) {
                    cameraId = id
                    maxLevel = level
                } else if (cameraId == null) {
                    cameraId = id
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Torch prep failed: ${e.message}")
        }
    }

    fun maxLevel(): Int = maxLevel

    fun hasLevels(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && maxLevel > 1

    /** Sets the torch strength. level is 1..maxLevel. */
    fun setLevel(context: Context, level: Int): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
        val id = cameraId ?: return false
        if (maxLevel <= 1) return false
        val manager = context.getSystemService(CameraManager::class.java) ?: return false
        return try {
            manager.turnOnTorchWithStrengthLevel(id, level.coerceIn(1, maxLevel))
            true
        } catch (e: Exception) {
            Log.w(TAG, "Torch level failed: ${e.message}")
            false
        }
    }
}
