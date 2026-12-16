package com.buffy.dynamicisland

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.os.SystemClock
import android.service.notification.StatusBarNotification
import android.util.Log

/**
 * Stopwatch, ringing alarm and workout notifications. Countdown timers stay in
 * TimerManager; this class only handles the "counting up" cases.
 */
object ChronoManager {

    private const val TAG = "Chrono"

    class Stopwatch(
        val key: String,
        val startedAt: Long,
        val pause: PendingIntent?,
        val lap: PendingIntent?,
        val reset: PendingIntent?
    )

    class Alarm(
        val key: String,
        val title: String,
        val detail: String,
        val snooze: PendingIntent?,
        val dismiss: PendingIntent?
    )

    class Workout(
        val key: String,
        val title: String,
        val detail: String,
        val startedAt: Long,
        val pkg: String
    )

    var stopwatch: Stopwatch? = null
        private set
    var alarm: Alarm? = null
        private set
    var workout: Workout? = null
        private set

    var onChange: (() -> Unit)? = null

    /** Returns true when one of the three cards matched. */
    fun handle(context: Context, sbn: StatusBarNotification): Boolean {
        val notification = sbn.notification ?: return false
        val extras = notification.extras ?: return false
        val pkg = sbn.packageName
        val actions = notification.actions ?: emptyArray()

        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        val big = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim().orEmpty()
        val sub = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()?.trim().orEmpty()
        val clocks = pkg in CLOCK_PACKAGES

        // Ringing alarm: the system alarm category, with Snooze or Dismiss.
        val alarmCategory = notification.category == Notification.CATEGORY_ALARM
        if (alarmCategory && (find(actions, "snooze") != null || find(actions, "dismiss") != null)) {
            alarm = Alarm(
                key = sbn.key,
                title = title.ifBlank { "Alarm" },
                detail = listOf(text, sub).firstOrNull { it.isNotBlank() }.orEmpty(),
                snooze = find(actions, "snooze"),
                dismiss = find(actions, "dismiss", "stop", "off")
            )
            onChange?.invoke()
            return true
        }

        // Workout: fitness packages or the workout category.
        val workoutCategory = notification.category == Notification.CATEGORY_WORKOUT
        if ((pkg in FITNESS_PACKAGES || workoutCategory) &&
            notification.flags and Notification.FLAG_ONGOING_EVENT != 0
        ) {
            val started = if (notification.`when` > 0L) notification.`when`
            else System.currentTimeMillis()
            workout = Workout(
                key = sbn.key,
                title = title.ifBlank { "Workout" },
                detail = listOf(text, big, sub).firstOrNull { it.isNotBlank() }.orEmpty(),
                startedAt = started,
                pkg = pkg
            )
            onChange?.invoke()
            return true
        }

        // Stopwatch: a chronometer that counts up, from a clock package.
        if (clocks) {
            val chronometer = extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER, false)
            val countDown = extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN, false)
            val looksLikeStopwatch = listOf(title, text, big).any {
                it.contains("stopwatch", ignoreCase = true)
            }
            if ((chronometer && !countDown) || looksLikeStopwatch) {
                val started = if (notification.`when` in 1..System.currentTimeMillis()) {
                    notification.`when`
                } else {
                    System.currentTimeMillis()
                }
                stopwatch = Stopwatch(
                    key = sbn.key,
                    startedAt = started,
                    pause = find(actions, "pause"),
                    lap = find(actions, "lap"),
                    reset = find(actions, "reset", "stop", "delete")
                )
                onChange?.invoke()
                return true
            }
        }
        return false
    }

    fun handleRemoved(key: String) {
        var changed = false
        if (stopwatch?.key == key) {
            stopwatch = null
            changed = true
        }
        if (alarm?.key == key) {
            alarm = null
            changed = true
        }
        if (workout?.key == key) {
            workout = null
            changed = true
        }
        if (changed) onChange?.invoke()
    }

    fun stopwatchMillis(): Long {
        val sw = stopwatch ?: return 0L
        return (System.currentTimeMillis() - sw.startedAt).coerceAtLeast(0L)
    }

    fun workoutMillis(): Long {
        val w = workout ?: return 0L
        return (System.currentTimeMillis() - w.startedAt).coerceAtLeast(0L)
    }

    fun sendSnooze() = send(alarm?.snooze)

    fun sendDismiss() = send(alarm?.dismiss)

    fun pauseStopwatch() = send(stopwatch?.pause)

    fun lapStopwatch() = send(stopwatch?.lap)

    fun resetStopwatch() = send(stopwatch?.reset)

    private fun send(intent: PendingIntent?) {
        try {
            intent?.send()
        } catch (e: Exception) {
            Log.w(TAG, "Action failed: ${e.message}")
        }
    }

    private fun find(actions: Array<Notification.Action>, vararg words: String): PendingIntent? {
        for (action in actions) {
            val title = action.title?.toString()?.lowercase() ?: continue
            if (words.any { title.contains(it) }) return action.actionIntent
        }
        return null
    }

    private val CLOCK_PACKAGES = setOf(
        "com.google.android.deskclock",
        "com.android.deskclock",
        "com.oneplus.deskclock",
        "com.coloros.alarmclock",
        "com.miui.clock",
        "com.sec.android.app.clockpackage",
        "com.nothing.clock"
    )

    private val FITNESS_PACKAGES = setOf(
        "com.strava",
        "com.google.android.apps.fitness",
        "com.samsung.android.app.shealth",
        "com.nike.plusgps",
        "com.nothing.smartcenter",
        "com.nothing.ntwearable"
    )
}
