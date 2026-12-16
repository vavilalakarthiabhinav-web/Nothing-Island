package com.buffy.dynamicisland

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.util.Log

/** Watches the charger. */
class ChargingManager(
    private val context: Context,
    private val onPluggedIn: (Int) -> Unit,
    private val onLevelChanged: (Int, Boolean) -> Unit
) {

    private var batteryPercent = 0

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_POWER_CONNECTED -> onPluggedIn(level(intent))
                Intent.ACTION_BATTERY_CHANGED -> {
                    batteryPercent = level(intent)
                    val plugged = (intent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
                    onLevelChanged(batteryPercent, plugged || isCharging())
                }
            }
        }
    }

    fun start() {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_BATTERY_CHANGED)
        }
        try {
            context.registerReceiver(receiver, filter)
        } catch (e: Exception) {
            Log.w("Charging", "Receiver failed: ${e.message}")
        }
    }

    fun stop() {
        try {
            context.unregisterReceiver(receiver)
        } catch (e: Exception) {
            Log.w("Charging", "Unregister failed: ${e.message}")
        }
    }

    fun currentPercent(): Int = if (batteryPercent > 0) batteryPercent else level(null)

    private fun isCharging(): Boolean = try {
        val manager = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        manager.isCharging
    } catch (e: Exception) {
        false
    }

    private fun level(intent: Intent?): Int {
        val fromIntent = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        if (fromIntent >= 0 && scale > 0) {
            batteryPercent = fromIntent * 100 / scale
            return batteryPercent
        }
        return try {
            val manager = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
            manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).coerceIn(0, 100)
                .also { batteryPercent = it }
        } catch (e: Exception) {
            0
        }
    }
}
