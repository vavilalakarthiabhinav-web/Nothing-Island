package com.buffy.dynamicisland

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log

/**
 * Finds out when the Personal Hotspot (Wi-Fi tethering) is on.
 * It uses three sources because some phones block the hotspot broadcast:
 * the Wi-Fi AP state, the tether state and system hotspot notifications.
 */
object HotspotManager {

    private const val TAG = "HotspotManager"
    private const val HINT_TTL = 60_000L
    private const val POLL_MS = 15_000L

    var active: Boolean = false
        private set

    private var context: Context? = null
    private var listener: ((Boolean) -> Unit)? = null
    private var hint = false
    private var hintAt = 0L
    private var started = false

    private val handler = Handler(Looper.getMainLooper())

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            when (action) {
                "android.net.wifi.WIFI_AP_STATE_CHANGED" -> {
                    val state = intent.getIntExtra("wifi_state", 0)
                    hint = state == 13
                    hintAt = SystemClock.elapsedRealtime()
                    evaluate()
                }
                "android.net.conn.TETHER_STATE_CHANGED" -> {
                    val list = intent.getStringArrayListExtra("activeArray")
                    if (!list.isNullOrEmpty()) {
                        hint = true
                        hintAt = SystemClock.elapsedRealtime()
                    }
                    evaluate()
                }
            }
        }
    }

    private val poll = object : Runnable {
        override fun run() {
            if (hint && SystemClock.elapsedRealtime() - hintAt > HINT_TTL) hint = false
            evaluate()
            handler.postDelayed(this, POLL_MS)
        }
    }

    fun start(context: Context, onChange: (Boolean) -> Unit) {
        if (started) return
        started = true
        this.context = context.applicationContext
        listener = onChange
        val filter = IntentFilter().apply {
            addAction("android.net.wifi.WIFI_AP_STATE_CHANGED")
            addAction("android.net.conn.TETHER_STATE_CHANGED")
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                context.registerReceiver(receiver, filter)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Receiver failed: ${e.message}")
        }
        evaluate()
        handler.postDelayed(poll, POLL_MS)
    }

    fun stop() {
        if (!started) return
        started = false
        handler.removeCallbacksAndMessages(null)
        try {
            context?.unregisterReceiver(receiver)
        } catch (e: Exception) {
            Log.w(TAG, "Unregister failed: ${e.message}")
        }
        context = null
        listener = null
        hint = false
        active = false
    }

    /**
     * System hotspot notifications are the fallback for locked down phones.
     * Returns true when the notification is the hotspot one.
     */
    fun notificationHint(title: String, text: String, ongoing: Boolean): Boolean {
        if (!ongoing) return false
        val haystack = "$title $text".lowercase()
        if (!haystack.contains("hotspot") && !haystack.contains("tethering")) return false
        hint = true
        hintAt = SystemClock.elapsedRealtime()
        evaluate()
        return true
    }

    /** The hotspot notification is gone, so drop the fallback hint at once. */
    fun hotspotNotificationRemoved() {
        hint = false
        hintAt = 0L
        evaluate()
    }

    private fun evaluate() {
        val on = hint || wifiApOn()
        if (on == active) return
        active = on
        listener?.invoke(on)
    }

    private fun wifiApOn(): Boolean {
        val ctx = context ?: return false
        return try {
            val wifi = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            val method = WifiManager::class.java.getMethod("isWifiApEnabled")
            method.invoke(wifi) == true
        } catch (e: Exception) {
            false
        }
    }

}

