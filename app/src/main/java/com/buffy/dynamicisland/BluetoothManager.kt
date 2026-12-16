package com.buffy.dynamicisland

import android.Manifest
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log

/** Watches Bluetooth audio devices and their battery level. */
class BluetoothManager(
    private val context: Context,
    private val onConnected: (String, Int) -> Unit,
    private val onBatteryChanged: (String, Int) -> Unit
) {

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            val device = deviceFrom(intent) ?: return
            val name = nameOf(device)
            when (intent?.action) {
                BluetoothDevice.ACTION_ACL_CONNECTED -> {
                    if (isAudio(device)) onConnected(name, batteryOf(device))
                }
                ACTION_BATTERY_LEVEL -> {
                    val extra = intent.getIntExtra(EXTRA_BATTERY, -1)
                    val level = if (extra >= 0) extra else batteryOf(device)
                    onBatteryChanged(name, level)
                }
            }
        }
    }

    fun start() {
        val filter = IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(ACTION_BATTERY_LEVEL)
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
            } else {
                context.registerReceiver(receiver, filter)
            }
        } catch (e: Exception) {
            Log.w("Bluetooth", "Receiver failed: ${e.message}")
        }
    }

    fun stop() {
        try {
            context.unregisterReceiver(receiver)
        } catch (e: Exception) {
            Log.w("Bluetooth", "Unregister failed: ${e.message}")
        }
    }

    private fun deviceFrom(intent: Intent?): BluetoothDevice? = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent?.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
        }
    } catch (e: Exception) {
        null
    }

    private fun nameOf(device: BluetoothDevice): String = try {
        val hasPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        if (hasPermission) device.name ?: "Bluetooth device" else "Bluetooth device"
    } catch (e: Exception) {
        "Bluetooth device"
    }

    private fun isAudio(device: BluetoothDevice): Boolean = try {
        val major = device.bluetoothClass?.majorDeviceClass
        major == BluetoothClass.Device.Major.AUDIO_VIDEO ||
            device.bluetoothClass?.hasService(BluetoothClass.Service.AUDIO) == true
    } catch (e: Exception) {
        true
    }

    /** Battery level 0..100 or -1 when the device does not tell us. */
    private fun batteryOf(device: BluetoothDevice): Int {
        try {
            val method = device.javaClass.getMethod("getBatteryLevel")
            val value = method.invoke(device) as? Int
            if (value != null && value in 0..100) return value
        } catch (e: Exception) {
            // Some devices do not have this hidden method. That is fine.
        }
        return -1
    }

    private companion object {
        const val ACTION_BATTERY_LEVEL = "android.bluetooth.device.action.BATTERY_LEVEL_CHANGED"
        const val EXTRA_BATTERY = "android.bluetooth.device.extra.BATTERY_LEVEL"
    }
}
