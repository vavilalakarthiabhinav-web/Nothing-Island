package com.buffy.dynamicisland

import android.app.Notification
import android.content.Context
import android.graphics.Bitmap
import android.service.notification.StatusBarNotification
import android.util.Log

/**
 * Reads the Google Maps turn-by-turn navigation notification: the maneuver
 * icon, the distance to the next turn, the street and the arrival time.
 */
object MapsManager {

    private const val TAG = "MapsManager"
    private const val MAPS = "com.google.android.apps.maps"

    data class Nav(
        val key: String,
        val distance: String,
        val street: String,
        val eta: String,
        val icon: Bitmap?,
        val actions: List<Pair<String, android.app.PendingIntent>> = emptyList()
    )

    var current: Nav? = null
        private set

    private var listener: (() -> Unit)? = null

    private val distancePattern = Regex(
        """(\d+(?:[.,]\d+)?)\s?(m|km|mi|ft|yd)\b""",
        RegexOption.IGNORE_CASE
    )
    private val etaPattern = Regex(
        """(?:\bETA\b[^\d]{0,3})?(\d{1,2}:\d{2}\s?(?:am|pm)?)|(\d+\s?min)""",
        RegexOption.IGNORE_CASE
    )

    fun setListener(value: (() -> Unit)?) {
        listener = value
    }

    /** Returns true when this notification is a Maps navigation card. */
    fun handle(context: Context, sbn: StatusBarNotification): Boolean {
        if (sbn.packageName != MAPS) return false
        val notification = sbn.notification ?: return false
        val extras = notification.extras ?: return false
        if (notification.flags and Notification.FLAG_ONGOING_EVENT == 0) return false

        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
            ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString()?.trim().orEmpty()
        val sub = (extras.getCharSequence(Notification.EXTRA_SUB_TEXT)
            ?: extras.getCharSequence(Notification.EXTRA_INFO_TEXT))?.toString()?.trim().orEmpty()
        if (title.isEmpty() && text.isEmpty()) return false

        val distance = distancePattern.find("$title $text")?.value?.trim().orEmpty()
        val street = text.ifEmpty { title }
            .replace(distance, "")
            .trim(' ', '•', '-', ',', '·')
        val eta = sub.ifEmpty {
            etaPattern.find("$title $text")?.value?.trim().orEmpty()
        }

        val icon = notification.largeIcon
            ?: try {
                notification.smallIcon?.loadDrawable(context)
                    ?.let { MessageManager.drawableToBitmap(it) }
            } catch (e: Exception) {
                null
            }

        val actions = (notification.actions ?: emptyArray())
            .filter { !it.title.isNullOrBlank() }
            .take(3)
            .mapNotNull { action ->
                action.title?.toString()?.let { label -> label to action.actionIntent }
            }

        current = Nav(sbn.key, distance, street.ifEmpty { title }, eta, icon, actions)
        listener?.invoke()
        return true
    }

    fun handleRemoved(key: String) {
        if (current?.key == key) {
            current = null
            listener?.invoke()
        }
    }

    /** Runs the real notification action, for example Mute or End route. */
    fun sendAction(index: Int): Boolean {
        val pending = current?.actions?.getOrNull(index)?.second ?: return false
        return try {
            pending.send()
            true
        } catch (e: Exception) {
            Log.w(TAG, "Action failed: ${e.message}")
            false
        }
    }

    fun open(context: Context) {
        try {
            val intent = context.packageManager.getLaunchIntentForPackage(MAPS) ?: return
            intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        } catch (e: Exception) {
            Log.w(TAG, "Open Maps failed: ${e.message}")
        }
    }
}
