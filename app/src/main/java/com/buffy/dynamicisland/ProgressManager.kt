package com.buffy.dynamicisland

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.service.notification.StatusBarNotification
import android.util.Log

/**
 * File transfers (Quick Share, Bluetooth, Chrome, Download Manager) and the
 * SystemUI screen recorder. Both are ongoing notifications with a real state.
 *
 * The screen recording timer is strict: it only runs while the tracked
 * notification is an ongoing notification that still has a Stop action. A
 * 2-second watchdog and the removal callback kill it, so it can never become
 * a zombie counter after the recording ends.
 */
object ProgressManager {

    private const val TAG = "Progress"
    private const val WATCHDOG_MS = 2000L
    private const val STOP_FALLBACK_MS = 1500L

    class Transfer(
        val key: String,
        val title: String,
        val detail: String,
        val progress: Float,
        val cancel: PendingIntent?,
        val icon: Bitmap?
    )

    class Recording(
        val key: String,
        val startedAt: Long,
        val stop: PendingIntent?
    )

    var transfer: Transfer? = null
        private set
    var recording: Recording? = null
        private set

    var onChange: (() -> Unit)? = null

    /** Set by [MediaListenerService] so the watchdog can read the live list. */
    var activeFinder: (() -> Array<StatusBarNotification>?)? = null

    private val handler = Handler(Looper.getMainLooper())

    /** Every 2 seconds: is the tracked notification still an active recording? */
    private val watchdog = object : Runnable {
        override fun run() {
            val rec = recording ?: return
            val active = activeFinder?.invoke()
            if (active == null) {
                // No listener right now: keep the card, try again later.
                handler.postDelayed(this, WATCHDOG_MS)
                return
            }
            val match = active.firstOrNull { it.key == rec.key }
            if (match == null || !isActivelyRecording(match)) {
                clearRecording()
                return
            }
            handler.postDelayed(this, WATCHDOG_MS)
        }
    }

    /**
     * After a Stop tap: if the notification is gone or no longer recording,
     * clear the card. This is a fallback next to the removal callback.
     */
    private val stopFallback = object : Runnable {
        override fun run() {
            val rec = recording ?: return
            val active = activeFinder?.invoke() ?: return
            val match = active.firstOrNull { it.key == rec.key }
            if (match == null || !isActivelyRecording(match)) clearRecording()
        }
    }

    fun handle(context: Context, sbn: StatusBarNotification): Boolean {
        val notification = sbn.notification ?: return false
        val extras = notification.extras ?: return false
        val pkg = sbn.packageName
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        val big = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim().orEmpty()
        val sub = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()?.trim().orEmpty()
        val all = "$title $text $big $sub".trim()
        val ongoing = notification.flags and Notification.FLAG_ONGOING_EVENT != 0
        val actions = notification.actions ?: emptyArray()

        // SystemUI screen recorder: a red dot plus the recording clock.
        if (pkg == SYSTEM_UI) {
            val tracked = recording?.key == sbn.key
            if (isActivelyRecording(sbn)) {
                recording = Recording(
                    key = sbn.key,
                    startedAt = startTime(notification),
                    stop = find(actions, "stop", "end")
                )
                startWatchdog()
                onChange?.invoke()
                return true
            }
            // The tracked recording just ended, or a "saved" notice arrived.
            if (tracked) clearRecording()
            else if (saysFinished(all) || !ongoing) validateRecording()
            return false
        }

        val max = extras.getInt(Notification.EXTRA_PROGRESS_MAX, 0)
        val value = extras.getInt(Notification.EXTRA_PROGRESS, 0)
        if (max <= 0 || !ongoing) return false
        val lower = all.lowercase()
        val known = pkg in TRANSFER_PACKAGES || listOf(
            "download", "downloading", "transfer", "sending", "receiving",
            "copying", "share", "upload"
        ).any { lower.contains(it) }
        if (!known) return false

        transfer = Transfer(
            key = sbn.key,
            title = title.ifBlank { text }.ifBlank { "Transfer" },
            detail = listOf(big, sub, text).firstOrNull { it.isNotBlank() && it != title }.orEmpty(),
            progress = (value.toFloat() / max).coerceIn(0f, 1f),
            cancel = find(actions, "cancel", "stop"),
            icon = notification.largeIcon
        )
        onChange?.invoke()
        return true
    }

    /**
     * True only for a real, running screen recording: ongoing, no finished
     * wording, and either a Stop action or a recording chronometer.
     */
    fun isActivelyRecording(sbn: StatusBarNotification): Boolean {
        if (sbn.packageName != SYSTEM_UI) return false
        val notification = sbn.notification ?: return false
        if (notification.flags and Notification.FLAG_ONGOING_EVENT == 0) return false
        val extras = notification.extras ?: return false
        val all = listOf(
            Notification.EXTRA_TITLE, Notification.EXTRA_TEXT,
            Notification.EXTRA_BIG_TEXT, Notification.EXTRA_SUB_TEXT
        ).joinToString(" ") { extras.getCharSequence(it)?.toString()?.trim().orEmpty() }
        if (saysFinished(all)) return false
        val lower = all.lowercase()
        val recordingWord = RECORDING_WORDS.any { lower.contains(it) }
        if (!recordingWord) return false
        val stop = (notification.actions ?: emptyArray()).any { action ->
            val label = action.title?.toString()?.lowercase().orEmpty()
            label.contains("stop") || label.contains("end")
        }
        val chronometer = extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER, false)
        return stop || chronometer
    }

    /** True when the text talks about a finished or saved recording. */
    private fun saysFinished(text: String): Boolean {
        val lower = text.lowercase()
        return FINISHED_WORDS.any { lower.contains(it) }
    }

    fun handleRemoved(key: String) {
        var changed = false
        if (transfer?.key == key) {
            transfer = null
            changed = true
        }
        if (recording?.key == key) {
            recording = null
            handler.removeCallbacks(watchdog)
            handler.removeCallbacks(stopFallback)
            changed = true
        }
        if (changed) onChange?.invoke()
    }

    fun cancelTransfer() = send(transfer?.cancel)

    /** Fires the real Stop action, then clears the card once it is gone. */
    fun stopRecording() {
        val rec = recording ?: return
        send(rec.stop)
        handler.removeCallbacks(stopFallback)
        stopFallback.let { handler.postDelayed(it, STOP_FALLBACK_MS) }
    }

    fun recordingMillis(): Long {
        val rec = recording ?: return 0L
        return (System.currentTimeMillis() - rec.startedAt).coerceAtLeast(0L)
    }

    /** Checks the tracked key against the live list; clears it when stale. */
    fun validateRecording() {
        val rec = recording ?: return
        val active = activeFinder?.invoke() ?: return
        val match = active.firstOrNull { it.key == rec.key }
        if (match == null || !isActivelyRecording(match)) clearRecording()
    }

    private fun startWatchdog() {
        handler.removeCallbacks(watchdog)
        handler.postDelayed(watchdog, WATCHDOG_MS)
    }

    private fun clearRecording() {
        if (recording == null) return
        recording = null
        handler.removeCallbacks(watchdog)
        handler.removeCallbacks(stopFallback)
        onChange?.invoke()
    }

    private fun startTime(notification: Notification): Long {
        val when0 = notification.`when`
        return if (when0 in 1..System.currentTimeMillis()) when0 else System.currentTimeMillis()
    }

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

    private const val SYSTEM_UI = "com.android.systemui"

    private val RECORDING_WORDS = listOf(
        "screen record", "recording", "record screen", "screen cast"
    )

    private val FINISHED_WORDS = listOf(
        "saved", "finished", "completed", "tap to view", "share", "delete"
    )

    private val TRANSFER_PACKAGES = setOf(
        "com.google.android.gms",
        "com.android.bluetooth",
        "com.android.providers.downloads",
        "com.android.chrome",
        "com.google.android.apps.nbu.files",
        "com.google.android.nearby.halfsheet",
        "com.android.documentsui",
        "com.nothing.sharing"
    )
}
