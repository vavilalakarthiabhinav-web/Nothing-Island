package com.buffy.dynamicisland

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.os.Bundle
import android.os.SystemClock
import android.service.notification.StatusBarNotification
import android.util.Log

/**
 * Reads the countdown timer notification from Google Clock and other clock
 * packages. It uses the chronometer extras first and a MM:SS text fallback.
 */
object TimerManager {

    private const val TAG = "TimerManager"

    private var endMillis = 0L
    private var notificationKey: String? = null
    private var pauseIntent: PendingIntent? = null
    private var resumeIntent: PendingIntent? = null
    private var cancelIntent: PendingIntent? = null
    private var paused = false

    /** Last wall clock reading, so a paused timer does not jump. */
    private var pausedLeft = 0L

    var onChange: (() -> Unit)? = null

    fun handle(context: Context, sbn: StatusBarNotification): Boolean {
        if (!IslandPrefs(context).timerEnabled) return false
        if (sbn.packageName !in CLOCK_PACKAGES) return false

        val notification = sbn.notification ?: return false
        val extras = notification.extras ?: return false
        val showsChronometer = extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER, false)
        val countsDown = extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN, false)
        var end = notification.`when`

        // Android 16 Clock uses a MetricStyle notification: no title, no text
        // and no chronometer extra. The live countdown is in the metrics list.
        val live = metricRemaining(extras)
        if (live != null) {
            end = System.currentTimeMillis() + live
        } else if (!showsChronometer || !countsDown || end <= 0L) {
            if (notification.flags and Notification.FLAG_ONGOING_EVENT == 0) return false
            val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
            val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
            val sub = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString().orEmpty()
            val parsed = parseClock("$title $text $sub") ?: return false
            end = System.currentTimeMillis() + parsed
        }

        endMillis = end
        notificationKey = sbn.key
        paused = false

        val actions = notification.actions ?: emptyArray()
        pauseIntent = find(actions, "pause")
        resumeIntent = find(actions, "resume", "start")
        cancelIntent = find(actions, "cancel", "dismiss", "stop", "delete")

        onChange?.invoke()
        return true
    }

    /** Reads the live countdown from a MetricStyle notification (Android 16+). */
    private fun metricRemaining(extras: Bundle): Long? {
        val list = try {
            @Suppress("DEPRECATION")
            extras.getParcelableArrayList<Bundle>(EXTRA_METRICS)
        } catch (e: Exception) {
            null
        } ?: return null
        for (item in list) {
            val value = item.getBundle("value") ?: continue
            val zero = value.getLong("zeroElapsedRealtime", 0L)
            if (value.getBoolean("countDown", false) && zero > 0L) {
                val left = zero - SystemClock.elapsedRealtime()
                if (left > 0L) return left
            }
            val endAt = value.getLong("endElapsedRealtime", 0L)
            if (endAt > 0L) {
                val left = endAt - SystemClock.elapsedRealtime()
                if (left > 0L) return left
            }
        }
        return null
    }

    fun handleRemoved(key: String) {        if (notificationKey == key) {
            clear()
            onChange?.invoke()
        }
    }

    fun isPaused(): Boolean = paused

    fun isRunning(): Boolean {
        if (endMillis <= 0L) return false
        if (!paused && endMillis <= System.currentTimeMillis()) {
            clear()
            return false
        }
        return true
    }

    fun remainingMillis(): Long {
        if (endMillis <= 0L) return 0L
        if (paused) return pausedLeft.coerceAtLeast(0L)
        val left = endMillis - System.currentTimeMillis()
        return if (left > 0) left else 0L
    }

    fun pause(context: Context) {
        if (!paused) {
            pausedLeft = remainingMillis()
            paused = true
        }
        send(pauseIntent)
        onChange?.invoke()
    }

    fun resume(context: Context) {
        if (paused) {
            endMillis = System.currentTimeMillis() + pausedLeft
            paused = false
        }
        send(resumeIntent)
        onChange?.invoke()
    }

    fun cancel(context: Context) {
        send(cancelIntent)
        clear()
        onChange?.invoke()
    }

    private fun clear() {
        endMillis = 0L
        notificationKey = null
        pauseIntent = null
        resumeIntent = null
        cancelIntent = null
        paused = false
        pausedLeft = 0L
    }

    private fun send(intent: PendingIntent?) {
        try {
            intent?.send()
        } catch (e: Exception) {
            Log.w(TAG, "Timer action failed: ${e.message}")
        }
    }

    private fun find(actions: Array<Notification.Action>, vararg words: String): PendingIntent? {
        for (action in actions) {
            val title = action.title?.toString()?.lowercase() ?: continue
            if (words.any { title.contains(it) }) return action.actionIntent
        }
        return null
    }

    /** Reads the first MM:SS or HH:MM:SS group of the text. */
    private fun parseClock(text: String): Long? {
        val match = CLOCK.find(text) ?: return null
        val parts = match.value.split(":").map { it.toLongOrNull() ?: return null }
        return when (parts.size) {
            2 -> (parts[0] * 60 + parts[1]) * 1000
            3 -> (parts[0] * 3600 + parts[1] * 60 + parts[2]) * 1000
            else -> null
        }
    }

    /** Bundle key of the live metric list in a MetricStyle notification. */
    private const val EXTRA_METRICS = "android.metrics"

    private val CLOCK = Regex("""\b(\d{1,2}:)?\d{1,2}:\d{2}\b""")

    private val CLOCK_PACKAGES = setOf(
        "com.google.android.deskclock",
        "com.android.deskclock",
        "com.oneplus.deskclock",
        "com.coloros.alarmclock",
        "com.miui.clock",
        "com.sec.android.app.clockpackage",
        "com.nothing.clock"
    )
}
