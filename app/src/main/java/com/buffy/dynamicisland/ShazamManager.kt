package com.buffy.dynamicisland

import android.app.Notification
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.service.notification.StatusBarNotification
import android.util.Log

/** Reads the Shazam and Google "find the song" notifications. */
object ShazamManager {

    private const val TAG = "Shazam"

    data class Match(
        val key: String,
        val listening: Boolean,
        val title: String,
        val artist: String,
        val icon: Bitmap?,
        val pkg: String
    )

    var current: Match? = null
        private set

    var onChange: (() -> Unit)? = null

    fun handle(context: Context, sbn: StatusBarNotification): Boolean {
        val pkg = sbn.packageName
        if (pkg !in PACKAGES) return false
        val notification = sbn.notification ?: return false
        val extras = notification.extras ?: return false
        val ongoing = notification.flags and Notification.FLAG_ONGOING_EVENT != 0

        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        val big = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim().orEmpty()
        val all = "$title $text $big".lowercase()
        if (all.isBlank()) return false
        if (pkg == GOOGLE) {
            // The Google app posts many ongoing cards. Keep only song search.
            if (!listOf("song", "listening", "identify", "shazam").any { all.contains(it) }) {
                return false
            }
        }

        val listening = ongoing && (
            all.contains("listening") ||
                all.contains("tap to shazam") ||
                all.contains("identify") ||
                (title.isBlank() && text.isEmpty())
            )
        val matched = !listening && title.isNotBlank()
        if (!listening && !matched) return false

        current = Match(
            key = sbn.key,
            listening = listening,
            title = if (matched) title else "Shazam",
            artist = if (matched) {
                big.ifBlank { text }.ifBlank { "Matched" }
            } else {
                "Listening..."
            },
            icon = notification.largeIcon,
            pkg = pkg
        )
        onChange?.invoke()
        return true
    }

    fun handleRemoved(key: String) {
        if (current?.key == key) {
            current = null
            onChange?.invoke()
        }
    }

    fun open(context: Context) {
        val pkg = current?.pkg ?: return
        try {
            val intent = context.packageManager.getLaunchIntentForPackage(pkg) ?: return
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        } catch (e: Exception) {
            Log.w(TAG, "Open failed: ${e.message}")
        }
    }

    private const val GOOGLE = "com.google.android.googlequicksearchbox"

    private val PACKAGES = setOf("com.shazam.android", GOOGLE)
}
