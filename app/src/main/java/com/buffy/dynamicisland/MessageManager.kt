package com.buffy.dynamicisland

import android.app.Notification
import android.app.PendingIntent
import android.app.Person
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.graphics.drawable.Icon
import android.os.Bundle
import android.service.notification.StatusBarNotification
import android.util.Log

/**
 * Reads WhatsApp and Instagram message notifications. It walks the
 * MessagingStyle history so the card can show the last few lines of the chat,
 * not only the newest one. It also drops repeated posts of the same message.
 */
object MessageManager {

    private const val TAG = "MessageManager"
    private const val DEDUPE_MS = 8_000L
    private const val STALE_MS = 10_000L
    private const val MAX_LINES = 5

    interface Listener {
        fun onMessage(message: Message)
    }

    data class Message(
        val key: String,
        val app: String,
        val sender: String,
        val text: String,
        val lines: List<String>,
        val avatar: Bitmap?,
        val contentIntent: PendingIntent?,
        val replyAction: Notification.Action?,
        val remoteInputs: Array<RemoteInput>
    )

    private class StyleData(
        val sender: String,
        val person: Person?,
        val lines: List<Pair<String, String>>
    )

    private var listener: Listener? = null

    /** Last time each sender and text was seen. */
    private val seen = HashMap<String, Long>()
    private val seenLock = Any()

    fun setListener(value: Listener?) {
        listener = value
    }

    /** Returns true when this notification became a message popup. */
    fun handle(context: Context, sbn: StatusBarNotification): Boolean {
        val notification = sbn.notification ?: return false
        val app = appOf(sbn.packageName) ?: return false
        val prefs = IslandPrefs(context)
        if (app == APP_WHATSAPP && !prefs.whatsappPopups) return false
        if (app == APP_INSTAGRAM && !prefs.instagramPopups) return false

        if (notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) return false
        if (notification.flags and Notification.FLAG_LOCAL_ONLY != 0) return false
        if (notification.flags and Notification.FLAG_ONGOING_EVENT != 0) return false
        if (notification.category == Notification.CATEGORY_CALL) return false
        if (notification.category == Notification.CATEGORY_TRANSPORT) return false
        if (System.currentTimeMillis() - sbn.postTime > STALE_MS) return false

        val extras = notification.extras ?: return false
        val style = readStyle(extras)

        val title = extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)
            ?.toString()?.trim().orEmpty()
            .ifEmpty { extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty() }
        val sender = title
            .ifEmpty { style?.sender.orEmpty() }
            .ifEmpty { style?.person?.name?.toString()?.trim().orEmpty() }
        val latest = style?.lines?.lastOrNull()?.second
            ?: (extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
                ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString()?.trim().orEmpty()
        if (sender.isEmpty() || latest.isEmpty()) return false
        if (!firstSeen(sbn.packageName, sender, latest)) return false

        val lines = (style?.lines ?: emptyList()).map { (who, text) ->
            if (who.isNotEmpty() && who != sender && !who.equals(sender, ignoreCase = true)) {
                "$who: $text"
            } else {
                text
            }
        }.ifEmpty { listOf(latest) }.takeLast(MAX_LINES)

        var avatar = try {
            style?.person?.icon?.loadDrawable(context)?.let { drawableToBitmap(it) }
        } catch (e: Exception) {
            null
        }
        if (avatar == null) avatar = iconToBitmap(context, extras.get(Notification.EXTRA_LARGE_ICON_BIG))
        if (avatar == null) avatar = iconToBitmap(context, extras.get(Notification.EXTRA_LARGE_ICON))
        if (avatar == null) avatar = iconToBitmap(context, extras.get(Notification.EXTRA_SMALL_ICON))

        val action = replyActionOf(notification)
        val message = Message(
            key = sbn.key,
            app = app,
            sender = sender,
            text = latest,
            lines = lines,
            avatar = avatar,
            contentIntent = notification.contentIntent,
            replyAction = action,
            remoteInputs = action?.remoteInputs ?: emptyArray()
        )
        listener?.onMessage(message)
        return true
    }

    /** Reads the recent messages of a MessagingStyle notification. */
    private fun readStyle(extras: Bundle): StyleData? {
        val raw = try {
            @Suppress("DEPRECATION")
            extras.getParcelableArray(Notification.EXTRA_MESSAGES)
        } catch (e: Exception) {
            null
        } ?: return null
        val bundles = raw.filterIsInstance<Bundle>()
        if (bundles.isEmpty()) return null

        val lines = ArrayList<Pair<String, String>>()
        var lastSender = ""
        var lastPerson: Person? = null
        for (bundle in bundles.takeLast(MAX_LINES)) {
            val text = bundle.getCharSequence("text")?.toString()?.trim().orEmpty()
            if (text.isEmpty()) continue
            val person = try {
                @Suppress("DEPRECATION")
                (bundle.getParcelable("sender_person") as? Person)
            } catch (e: Exception) {
                null
            }
            val who = person?.name?.toString()?.trim()
                ?: bundle.getCharSequence("sender")?.toString()?.trim().orEmpty()
            if (person != null) lastPerson = person
            if (who.isNotEmpty()) lastSender = who
            lines.add(who to text)
        }
        if (lines.isEmpty()) return null
        return StyleData(lastSender, lastPerson, lines)
    }

    /** True when this sender and text were not seen in the last 8 seconds. */
    private fun firstSeen(pkg: String, sender: String, text: String): Boolean {
        val now = System.currentTimeMillis()
        val key = "$pkg|$sender|$text"
        synchronized(seenLock) {
            val when1 = seen[key]
            if (when1 != null && now - when1 < DEDUPE_MS) return false
            val old = seen.entries.filter { now - it.value > DEDUPE_MS }.map { it.key }
            for (item in old) seen.remove(item)
            seen[key] = now
            return true
        }
    }

    fun reply(context: Context, message: Message, text: String): Boolean {
        val action = message.replyAction ?: return false
        if (text.isBlank()) return false
        return try {
            val inputs = action.remoteInputs ?: return false
            val results = Bundle()
            for (input in inputs) results.putCharSequence(input.resultKey, text)
            val intent = Intent()
            RemoteInput.addResultsToIntent(inputs, intent, results)
            action.actionIntent.send(context, 0, intent)
            true
        } catch (e: Exception) {
            Log.w(TAG, "Reply failed: ${e.message}")
            false
        }
    }

    fun openChat(context: Context, message: Message): Boolean {
        return try {
            message.contentIntent?.send(context, 0, null)
            true
        } catch (e: Exception) {
            Log.w(TAG, "Open chat failed: ${e.message}")
            false
        }
    }

    private fun replyActionOf(notification: Notification): Notification.Action? {
        val actions = notification.actions ?: return null
        return actions.firstOrNull { !it.remoteInputs.isNullOrEmpty() }
    }

    private fun appOf(pkg: String): String? = when (pkg) {
        "com.whatsapp", "com.whatsapp.w4b" -> APP_WHATSAPP
        "com.instagram.android" -> APP_INSTAGRAM
        else -> null
    }

    private fun iconToBitmap(context: Context, raw: Any?): Bitmap? {
        val icon = raw as? Icon ?: return null
        return try {
            drawableToBitmap(icon.loadDrawable(context))
        } catch (e: Exception) {
            null
        }
    }

    fun drawableToBitmap(drawable: Drawable?): Bitmap? {
        if (drawable == null) return null
        val width = drawable.intrinsicWidth.coerceAtLeast(1)
        val height = drawable.intrinsicHeight.coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, canvas.width, canvas.height)
        drawable.draw(canvas)
        return bitmap
    }

    const val APP_WHATSAPP = "whatsapp"
    const val APP_INSTAGRAM = "instagram"
}
