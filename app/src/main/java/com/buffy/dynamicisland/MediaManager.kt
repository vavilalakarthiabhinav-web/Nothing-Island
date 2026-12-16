package com.buffy.dynamicisland

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.Rating
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.SystemClock
import android.provider.Settings
import android.util.Log

/**
 * Finds the active media session and sends small updates to the island.
 * It uses two sources: the active sessions list and the media session token
 * of media notifications. All calls come back on a binder thread, so callers
 * must switch to the main thread before they touch views.
 */
object MediaManager {

    private const val TAG = "MediaManager"

    private var listener: (() -> Unit)? = null
    private var controller: MediaController? = null

    @Volatile var title: String = ""
        private set
    @Volatile var artist: String = ""
        private set
    @Volatile var art: Bitmap? = null
        private set
    @Volatile var playing: Boolean = false
        private set
    @Volatile var durationMs: Long = 0L
        private set
    @Volatile var packageName: String = ""
        private set
    @Volatile var favorite: Boolean = false
        private set

    private var basePosition: Long = 0L
    private var baseAt: Long = 0L
    private var speed: Float = 1f

    private var notificationArt: Bitmap? = null
    private var notificationPackage: String = ""
    private var notificationTitle: String = ""
    private var notificationText: String = ""
    private var lastRefresh = 0L

    /** A paused track stays in the island for this long, then it drops. */
    private var lastPlayingAt = SystemClock.elapsedRealtime() - PAUSE_GRACE

    private val callback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = pull()
        override fun onPlaybackStateChanged(state: PlaybackState?) = pull()
        override fun onSessionDestroyed() {
            controller = null
            clear()
            push()
        }
    }

    fun setListener(value: (() -> Unit)?) {
        listener = value
    }

    fun refresh(context: Context, force: Boolean = false) {
        val now = SystemClock.uptimeMillis()
        if (!force && now - lastRefresh < 400) return
        lastRefresh = now

        val manager = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager
            ?: return
        val component = ComponentName(context, MediaListenerService::class.java)
        val sessions = try {
            manager.getActiveSessions(component)
        } catch (e: Exception) {
            Log.w(TAG, "No media sessions: ${e.message}")
            return
        }

        // Only music that is playing, or paused a moment ago, may show up.
        val best = sessions.firstOrNull {
            val state = it.playbackState?.state
            state == PlaybackState.STATE_PLAYING || state == PlaybackState.STATE_BUFFERING
        }
        if (best == null) {
            if (controller != null) {
                if (active()) pull() else detachAndClear()
            }
            return
        }

        if (best.sessionToken != controller?.sessionToken) {
            attach(MediaController(context.applicationContext, best.sessionToken))
        } else {
            pull()
        }
    }

    /** True while playing, or during the short pause grace period. */
    fun active(): Boolean {
        if (playing) return true
        return SystemClock.elapsedRealtime() - lastPlayingAt < PAUSE_GRACE
    }

    /**
     * Drops the media layer when it is stopped, dismissed, empty or paused for
     * more than ten seconds. This is what frees the island to Standby Mode.
     */
    fun expireIfIdle() {
        if (controller == null) return
        if (playing) return
        val idle = SystemClock.elapsedRealtime() - lastPlayingAt
        val empty = title.isEmpty() && art == null
        if (!empty && idle < PAUSE_GRACE) return
        detachAndClear()
    }

    private fun detachAndClear() {
        try {
            controller?.unregisterCallback(callback)
        } catch (e: Exception) {
            Log.w(TAG, "Detach failed: ${e.message}")
        }
        controller = null
        clear()
        push()
    }

    /** The notification listener passes the session of a media notification. */
    fun attachSession(context: Context, token: MediaSession.Token) {
        if (controller?.sessionToken == token) return
        try {
            attach(MediaController(context.applicationContext, token))
        } catch (e: Exception) {
            Log.w(TAG, "Attach failed: ${e.message}")
        }
    }

    private fun attach(next: MediaController) {
        controller?.unregisterCallback(callback)
        controller = next
        try {
            next.registerCallback(callback)
        } catch (e: Exception) {
            Log.w(TAG, "Callback failed: ${e.message}")
        }
        pull()
    }

    /** Cover art and text from the notification, used when metadata is empty. */
    fun offerNotificationArt(pkg: String, bitmap: Bitmap) {
        notificationPackage = pkg
        notificationArt = bitmap
        val current = controller ?: return
        if (current.packageName == pkg) pull()
    }

    fun offerNotificationText(pkg: String, song: String, artistName: String) {
        notificationPackage = pkg
        if (song.isNotBlank()) notificationTitle = song
        if (artistName.isNotBlank()) notificationText = artistName
        val current = controller ?: return
        if (current.packageName == pkg) pull()
    }

    /** The live position of the current track, computed smoothly. */
    fun positionNow(): Long {
        val raw = if (playing) {
            basePosition + ((SystemClock.elapsedRealtime() - baseAt) * speed).toLong()
        } else {
            basePosition
        }
        val limit = if (durationMs > 0L) durationMs else Long.MAX_VALUE
        return raw.coerceIn(0L, limit)
    }

    fun seekTo(positionMs: Long) {
        val c = controller ?: return
        try {
            c.transportControls.seekTo(positionMs.coerceAtLeast(0L))
            basePosition = positionMs
            baseAt = SystemClock.elapsedRealtime()
            push()
        } catch (e: Exception) {
            Log.w(TAG, "Seek failed: ${e.message}")
        }
    }

    fun toggleFavorite(): Boolean {
        val c = controller ?: return false
        val next = !favorite
        return try {
            c.transportControls.setRating(Rating.newHeartRating(next))
            favorite = next
            push()
            true
        } catch (e: Exception) {
            Log.w(TAG, "Like failed: ${e.message}")
            false
        }
    }

    fun playPause() {
        val c = controller ?: return
        try {
            if (c.playbackState?.state == PlaybackState.STATE_PLAYING) c.transportControls.pause()
            else c.transportControls.play()
        } catch (e: Exception) {
            Log.w(TAG, "playPause failed: ${e.message}")
        }
    }

    fun next() = safe { controller?.transportControls?.skipToNext() }

    fun previous() = safe { controller?.transportControls?.skipToPrevious() }

    /** Opens the volume panel, which also lists the audio output. */
    fun showOutputPanel(context: Context) {
        try {
            val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            audio.adjustStreamVolume(
                AudioManager.STREAM_MUSIC,
                AudioManager.ADJUST_SAME,
                AudioManager.FLAG_SHOW_UI
            )
        } catch (e: Exception) {
            try {
                context.startActivity(
                    Intent(Settings.Panel.ACTION_VOLUME)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } catch (inner: Exception) {
                Log.w(TAG, "Output panel failed: ${inner.message}")
            }
        }
    }

    fun openApp(context: Context) {
        val pkg = controller?.packageName ?: packageName
        if (pkg.isBlank()) return
        try {
            val intent = context.packageManager.getLaunchIntentForPackage(pkg) ?: return
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        } catch (e: Exception) {
            Log.w(TAG, "openApp failed: ${e.message}")
        }
    }

    private fun safe(block: () -> Unit) {
        try {
            block()
        } catch (e: Exception) {
            Log.w(TAG, "Media control failed: ${e.message}")
        }
    }

    private fun pull() {
        val c = controller ?: return
        val rawState = try {
            c.playbackState?.state
        } catch (e: Exception) {
            null
        }
        if (rawState == PlaybackState.STATE_STOPPED ||
            rawState == PlaybackState.STATE_NONE ||
            rawState == PlaybackState.STATE_ERROR
        ) {
            detachAndClear()
            return
        }
        val meta = try {
            c.metadata
        } catch (e: Exception) {
            null
        }
        val fromNotification = notificationPackage == c.packageName
        val song = fallback(
            meta?.getString(MediaMetadata.METADATA_KEY_TITLE),
            meta?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE),
            if (fromNotification) notificationTitle else null
        )
        val by = fallback(
            meta?.getString(MediaMetadata.METADATA_KEY_ARTIST),
            meta?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST),
            meta?.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE),
            if (fromNotification) notificationText else null
        )
        val metaArt = meta?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: meta?.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: meta?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        val duration = meta?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L

        if (song != null) title = song
        if (by != null) artist = by
        if (metaArt != null) art = metaArt
        else if (fromNotification && notificationArt != null) art = notificationArt
        if (duration > 0L) durationMs = duration
        packageName = c.packageName

        val state = try {
            c.playbackState
        } catch (e: Exception) {
            null
        }
        playing = state?.state == PlaybackState.STATE_PLAYING
        if (playing) lastPlayingAt = SystemClock.elapsedRealtime()
        speed = state?.playbackSpeed?.takeIf { it > 0f } ?: 1f
        basePosition = (state?.position ?: 0L).coerceAtLeast(0L)
        baseAt = SystemClock.elapsedRealtime()
        if (!playing) speed = 1f
        push()
    }

    private fun fallback(vararg values: String?): String? =
        values.firstOrNull { !it.isNullOrBlank() }?.trim()

    private fun clear() {
        title = ""
        artist = ""
        art = null
        playing = false
        lastPlayingAt = SystemClock.elapsedRealtime() - PAUSE_GRACE
        durationMs = 0L
        packageName = ""
        favorite = false
        basePosition = 0L
        baseAt = SystemClock.elapsedRealtime()
        notificationArt = null
        notificationPackage = ""
        notificationTitle = ""
        notificationText = ""
    }

    private fun push() {
        listener?.invoke()
    }

    private const val PAUSE_GRACE = 10_000L
}
