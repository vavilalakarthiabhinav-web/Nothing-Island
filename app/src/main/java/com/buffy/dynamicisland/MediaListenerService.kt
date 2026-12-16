package com.buffy.dynamicisland

import android.app.Notification
import android.content.ComponentName
import android.media.session.MediaSession
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log

/**
 * Needs notification access. It reads media sessions, message notifications
 * and call notifications. It also asks the system to connect it again if it
 * drops.
 */
class MediaListenerService : NotificationListenerService() {

    private val handler = Handler(Looper.getMainLooper())

    /** Keys of the system hotspot notifications seen so far. */
    private val hotspotKeys = HashSet<String>()

    override fun onListenerConnected() {
        super.onListenerConnected()
        // The screen-recording watchdog reads the live list through this.
        ProgressManager.activeFinder = { activeSnapshot() }
        CallManager.activeFinder = { activeSnapshot() }
        MediaManager.refresh(this, force = true)
        // Calls must be found even when they were posted before we connected.
        try {
            val active = activeNotifications ?: emptyArray()
            for (sbn in active.sortedByDescending { it.postTime }) {
                if (CallManager.handle(this, sbn)) break
            }
            for (sbn in active) {
                val extras = sbn.notification.extras ?: continue
                val ongoing = sbn.notification.flags and
                    android.app.Notification.FLAG_ONGOING_EVENT != 0
                val title = extras.getCharSequence(android.app.Notification.EXTRA_TITLE)
                    ?.toString().orEmpty()
                val text = extras.getCharSequence(android.app.Notification.EXTRA_TEXT)
                    ?.toString().orEmpty()
                if (HotspotManager.notificationHint(title, text, ongoing)) hotspotKeys.add(sbn.key)
            }
            // A recording can start before we connect: pick it up now.
            active.firstOrNull { ProgressManager.isActivelyRecording(it) }?.let {
                ProgressManager.handle(this, it)
            }
        } catch (e: Exception) {
            Log.w("MediaListener", "Active scan failed: ${e.message}")
        }
    }

    /** Live notification list for the screen-recording watchdog. */
    private fun activeSnapshot(): Array<StatusBarNotification>? = try {
        activeNotifications
    } catch (e: Exception) {
        Log.w("MediaListener", "Active list failed: ${e.message}")
        null
    }

    override fun onDestroy() {
        ProgressManager.activeFinder = null
        CallManager.activeFinder = null
        super.onDestroy()
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        handler.postDelayed({
            try {
                requestRebind(ComponentName(this, MediaListenerService::class.java))
            } catch (e: Exception) {
                Log.w("MediaListener", "Rebind failed: ${e.message}")
            }
        }, 1000)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val notification = sbn ?: return
        try {
            // Calls come first, before message filters and ongoing checks.
            // An ongoing WhatsApp call has FLAG_ONGOING_EVENT set.
            if (CallManager.handle(this, notification)) {
                readMedia(notification)
                MediaManager.refresh(this)
                return
            }
            CallManager.validateCurrent()
            MessageManager.handle(this, notification)
            // Counting-up notifications are not timers, so they are read first.
            val countUp = ChronoManager.handle(this, notification)
            if (!countUp) TimerManager.handle(this, notification)
            MapsManager.handle(this, notification)
            ShazamManager.handle(this, notification)
            ProgressManager.handle(this, notification)
            LiveActivityParser.handle(this, notification)
            val extras = notification.notification.extras
            if (extras != null) {
                val title = extras.getCharSequence(android.app.Notification.EXTRA_TITLE)
                    ?.toString().orEmpty()
                val text = extras.getCharSequence(android.app.Notification.EXTRA_TEXT)
                    ?.toString().orEmpty()
                val ongoing = notification.notification.flags and
                    android.app.Notification.FLAG_ONGOING_EVENT != 0
                if (HotspotManager.notificationHint(title, text, ongoing)) {
                    hotspotKeys.add(notification.key)
                }
            }
        } catch (e: Exception) {
            Log.w("MediaListener", "Popup parse failed: ${e.message}")
        }
        // A SystemUI update can also mean "recording stopped".
        if (notification.packageName == "com.android.systemui") ProgressManager.validateRecording()
        readMedia(notification)
        MediaManager.refresh(this)
    }

    /** Takes the media session token and text straight from the notification. */
    private fun readMedia(notification: StatusBarNotification) {
        val extras = notification.notification.extras ?: return
        try {
            @Suppress("DEPRECATION")
            val token = extras.getParcelable(Notification.EXTRA_MEDIA_SESSION) as? MediaSession.Token
            if (token != null) {
                MediaManager.attachSession(this, token)
            }
            val bitmap: android.graphics.Bitmap? = notification.notification.largeIcon
            if (bitmap != null) MediaManager.offerNotificationArt(notification.packageName, bitmap)

            val song = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
            val sub = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
            val info = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString().orEmpty()
            MediaManager.offerNotificationText(notification.packageName, song, listOf(sub, info)
                .firstOrNull { it.isNotBlank() } ?: "")
        } catch (e: Exception) {
            Log.w("MediaListener", "Media read failed: ${e.message}")
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        val key = sbn?.key
        if (key != null) {
            CallManager.handleRemoved(key)
            TimerManager.handleRemoved(key)
            MapsManager.handleRemoved(key)
            ChronoManager.handleRemoved(key)
            ShazamManager.handleRemoved(key)
            ProgressManager.handleRemoved(key)
            LiveActivityParser.handleRemoved(key)
            if (hotspotKeys.remove(key) && hotspotKeys.isEmpty()) {
                HotspotManager.hotspotNotificationRemoved()
            }
        }
        MediaManager.refresh(this)
    }
}
