package com.buffy.dynamicisland

import android.Manifest
import android.app.ActivityOptions
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.app.Person
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.Icon
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.ContactsContract
import android.telecom.TelecomManager
import android.service.notification.StatusBarNotification
import android.util.Log

/**
 * Finds incoming and ongoing calls, including WhatsApp and Instagram VoIP.
 * It uses call notifications first and falls back to TelecomManager for
 * normal phone calls.
 */
object CallManager {

    private const val TAG = "CallManager"

    enum class Phase { INCOMING, ONGOING }

    data class Call(
        val key: String?,
        val phase: Phase,
        val caller: String,
        val avatar: Bitmap?,
        val startMillis: Long,
        val answer: PendingIntent?,
        val decline: PendingIntent?,
        val hangUp: PendingIntent?,
        val mute: PendingIntent?,
        val speaker: PendingIntent?,
        val app: String,
        val source: String
    )

    interface Listener {
        fun onIncoming(call: Call)
        fun onOngoing(call: Call)
        fun onEnded()
    }

    private var listener: Listener? = null

    /** Live notification list for stale-call cleanup. */
    var activeFinder: (() -> Array<StatusBarNotification>?)? = null

    var current: Call? = null
        private set

    var muted: Boolean = false
        private set
    var speaker: Boolean = false
        private set

    private var fromTelecom = false

    /** Contact names found for unknown numbers, kept to avoid repeat lookups. */
    private val contactCache = HashMap<String, Pair<String, Bitmap?>?>()

    private val actionWords = listOf(
        "answer", "accept", "decline", "reject", "hang up",
        "hangup", "end call", "end", "mute", "speaker", "return to call"
    )

    private val callWords = listOf(
        "incoming voice call", "incoming video call",
        "ongoing voice call", "ongoing video call",
        "whatsapp voice call", "whatsapp video call",
        "calling", "ringing"
    )

    fun setListener(value: Listener?) {
        listener = value
    }

    /** True for a missed-call or finished-call notice, never a live call. */
    fun isMissedNotice(n: Notification): Boolean {
        if (n.category == "missed_call") return true
        val text = textOf(n)
        return text.contains("missed") || text.contains("call ended") ||
            text.contains("unanswered") || text.contains("call was declined")
    }

    /** Returns true when this notification is a call. */
    fun handle(context: Context, sbn: StatusBarNotification): Boolean {
        val notification = sbn.notification ?: return false
        if (isMissedNotice(notification)) {
            // The ringing notification can turn into a missed-call notice.
            if (current != null && current?.key == sbn.key) markEnded()
            return false
        }
        if (!isCall(sbn, notification)) return false

        val extras = notification.extras
        val actions = notification.actions ?: emptyArray()
        val person = try {
            @Suppress("DEPRECATION")
            extras?.getParcelable("android.callPerson") as? Person
        } catch (e: Exception) {
            null
        }
        var caller = person?.name?.toString()?.trim().orEmpty()
            .ifEmpty { extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty() }
            .ifEmpty {
                extras?.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)
                    ?.toString()?.trim().orEmpty()
            }
        var avatar = iconBitmap(context, person?.icon)
            ?: avatarOf(context, extras?.get(Notification.EXTRA_LARGE_ICON_BIG))
            ?: avatarOf(context, extras?.get(Notification.EXTRA_LARGE_ICON))
            ?: avatarOf(context, extras?.get(Notification.EXTRA_SMALL_ICON))

        // A bare phone number: look the name and photo up in the contacts.
        if (isNumber(caller)) {
            val found = lookupContact(context, caller)
            if (found != null) {
                caller = found.first
                if (found.second != null) avatar = found.second
            }
        }
        if (caller.isEmpty()) caller = "Call"

        var answer = extraIntent(extras, "answer", "accept")
            ?: actionOf(actions, "answer", "accept", "pick up")
        var decline = extraIntent(extras, "decline", "reject")
            ?: actionOf(actions, "decline", "reject", "dismiss")
        var hangUp = extraIntent(extras, "hangup", "hang_up", "hang up", "endcall", "end_call")
            ?: actionOf(actions, "hang up", "hangup", "end call", "end")
        val mute = extraIntent(extras, "mute") ?: actionOfExact(actions, "mute")
        val speaker = extraIntent(extras, "speaker") ?: actionOfExact(actions, "speaker")
        // One button may carry the name of the other action.
        if (answer != null && decline != null && answer == decline) decline = null

        val incoming = isIncoming(notification, extras, actions)
        val phase = if (incoming) Phase.INCOMING else Phase.ONGOING

        val sameCall = current != null && current?.caller == caller &&
            phase == Phase.ONGOING && current?.phase == Phase.ONGOING
        val start = if (sameCall) {
            current?.startMillis ?: System.currentTimeMillis()
        } else if (phase == Phase.ONGOING && notification.`when` > 0L) {
            notification.`when`
        } else {
            System.currentTimeMillis()
        }

        val app = appOf(sbn.packageName) ?: "other"
        val call = Call(
            key = sbn.key,
            phase = phase,
            caller = caller,
            avatar = avatar,
            startMillis = start,
            answer = answer,
            decline = decline,
            hangUp = hangUp,
            mute = mute,
            speaker = speaker,
            app = app,
            source = when (app) {
                "whatsapp" -> "WhatsApp"
                "instagram" -> "Instagram"
                else -> "mobile"
            }
        )
        fromTelecom = false
        current = call
        if (phase == Phase.INCOMING) listener?.onIncoming(call) else listener?.onOngoing(call)
        return true
    }

    /**
     * Bulletproof check for a call. WhatsApp and Instagram do not always set
     * Notification.CATEGORY_CALL, so the extras, the CallStyle template,
     * the action titles and the text are used too.
     */
    private fun isCall(sbn: StatusBarNotification, n: Notification): Boolean {
        val pkg = sbn.packageName
        if (isMissedNotice(n)) return false
        val extras = n.extras
        // A chat message is never a call, even from a call app.
        if (isMessaging(n)) return false
        if (n.category == Notification.CATEGORY_CALL) return true
        val template = extras?.getString(Notification.EXTRA_TEMPLATE).orEmpty()
        if (template.contains("CallStyle", ignoreCase = true)) return true
        if (extraIntent(extras, "answer", "accept") != null) return true
        if (extraIntent(extras, "decline", "reject") != null) return true
        if (extraIntent(extras, "hangup", "hang_up", "hang up") != null) return true
        if (n.fullScreenIntent != null) return true
        if (actionOf(n.actions ?: emptyArray(), "answer", "accept") != null) return true
        if (actionOf(n.actions ?: emptyArray(), "decline", "reject") != null) return true
        if (actionOf(n.actions ?: emptyArray(), "hang up", "hangup", "end call") != null) return true

        // Weaker signals: only accept them from chat, phone and VoIP apps.
        if (!isCallApp(pkg)) return false
        if (actionOf(n.actions ?: emptyArray(), "end") != null) return true
        if (actionOfExact(n.actions ?: emptyArray(), "mute") != null) return true
        if (actionOfExact(n.actions ?: emptyArray(), "speaker") != null) return true
        val channel = n.channelId.orEmpty().lowercase()
        if (channel.contains("call")) return true
        val text = textOf(n)
        if (callWords.any { text.contains(it) }) return true
        if (text.contains("ongoing") || text.contains("calling")) return true
        // A WhatsApp call shows the caller name with the Answer button only.
        return false
    }

    /** True for chat, mail and other message notifications. */
    private fun isMessaging(n: Notification): Boolean {
        when (n.category) {
            Notification.CATEGORY_MESSAGE,
            Notification.CATEGORY_EMAIL,
            Notification.CATEGORY_SOCIAL,
            Notification.CATEGORY_EVENT,
            Notification.CATEGORY_REMINDER -> return true
        }
        val extras = n.extras ?: return false
        val template = extras.getString(Notification.EXTRA_TEMPLATE).orEmpty()
        if (template.contains("MessagingStyle", ignoreCase = true)) return true
        if (extras.containsKey(Notification.EXTRA_MESSAGES)) return true
        if (extras.containsKey("android.messagingUser")) return true
        return false
    }

    private fun isIncoming(
        n: Notification,
        extras: Bundle?,
        actions: Array<Notification.Action>
    ): Boolean {
        if (n.fullScreenIntent != null) return true
        if (extraIntent(extras, "answer", "accept") != null) return true
        if (extraIntent(extras, "decline", "reject") != null) return true
        if (actionOf(actions, "answer", "accept", "pick up") != null) return true
        return textOf(n).contains("incoming")
    }

    private fun textOf(n: Notification): String {
        val extras = n.extras ?: return ""
        val parts = listOf(
            extras.getCharSequence(Notification.EXTRA_TITLE),
            extras.getCharSequence(Notification.EXTRA_TEXT),
            extras.getCharSequence(Notification.EXTRA_BIG_TEXT),
            extras.getCharSequence(Notification.EXTRA_SUB_TEXT),
            extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)
        )
        return parts.joinToString(" ") { it?.toString().orEmpty() }.lowercase()
    }

    fun handleRemoved(key: String) {
        val call = current ?: return
        if (call.key == key) {
            current = null
            fromTelecom = false
            listener?.onEnded()
        }
    }

    /** Clears the call when its notification is gone from the active list. */
    fun validateCurrent() {
        val call = current ?: return
        val key = call.key ?: return
        val active = try {
            activeFinder?.invoke()
        } catch (e: Exception) {
            null
        } ?: return
        if (active.none { it.key == key }) {
            Log.w(TAG, "Call notification gone, clearing the call")
            markEnded()
        }
    }

    /** Checks normal phone calls. The notification path is tried first. */
    fun poll(context: Context) {
        validateCurrent()
        val manager = context.getSystemService(TelecomManager::class.java) ?: return
        if (!canReadPhone(context)) return

        try {
            val inCall = manager.isInCall
            if (inCall && current == null) {
                val call = Call(
                    null, Phase.ONGOING, "Ongoing call", null,
                    System.currentTimeMillis(), null, null, null, null, null,
                    "phone", "mobile"
                )
                fromTelecom = true
                current = call
                listener?.onOngoing(call)
            } else if (!inCall && fromTelecom) {
                fromTelecom = false
                current = null
                listener?.onEnded()
            }
        } catch (e: SecurityException) {
            Log.w(TAG, "Telecom read blocked")
        } catch (e: Exception) {
            Log.w(TAG, "Telecom poll failed: ${e.message}")
        }
    }

    /**
     * Answers the call: notification answer intent first, then the telecom
     * ringtone accept. Returns true when one path worked.
     */
    fun accept(context: Context): Boolean {
        val call = current
        if (call != null) {
            val intent = call.answer
            if (intent != null && send(context, intent)) {
                markOngoing(call)
                return true
            }
        }
        if (!canAnswerPhone(context)) return false
        return try {
            val telecom = context.getSystemService(TelecomManager::class.java) ?: return false
            telecom.acceptRingingCall()
            call?.let { markOngoing(it) }
            true
        } catch (e: Exception) {
            Log.w(TAG, "Accept failed: ${e.message}")
            false
        }
    }

    fun decline(context: Context): Boolean {
        val call = current
        if (call == null) return try {
            context.getSystemService(TelecomManager::class.java)?.endCall()
            true
        } catch (e: Exception) {
            false
        }
        call.decline?.let { if (send(context, it)) { markEnded(); return true } }
        call.hangUp?.let { if (send(context, it)) { markEnded(); return true } }
        return endCall(context)
    }

    fun hangUp(context: Context): Boolean {
        val call = current ?: return endCall(context)
        call.hangUp?.let { if (send(context, it)) { markEnded(); return true } }
        call.decline?.let { if (send(context, it)) { markEnded(); return true } }
        return endCall(context)
    }

    fun toggleMute(context: Context): Boolean {
        // WhatsApp and Instagram control the mic inside their own call screen.
        val intent = current?.mute
        if (intent != null) {
            send(context, intent)
            muted = !muted
            return muted
        }
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return muted
        muted = !audio.isMicrophoneMute
        return try {
            audio.isMicrophoneMute = muted
            muted
        } catch (e: Exception) {
            Log.w(TAG, "Mute failed: ${e.message}")
            !muted
        }
    }

    fun toggleSpeaker(context: Context): Boolean {
        val intent = current?.speaker
        if (intent != null) {
            send(context, intent)
            speaker = !speaker
            return speaker
        }
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return speaker
        speaker = !audio.isSpeakerphoneOn
        return try {
            audio.isSpeakerphoneOn = speaker
            speaker
        } catch (e: Exception) {
            Log.w(TAG, "Speaker failed: ${e.message}")
            !speaker
        }
    }

    private fun markOngoing(call: Call) {
        current = call.copy(phase = Phase.ONGOING, answer = null, startMillis = System.currentTimeMillis())
        listener?.onOngoing(current!!)
    }

    private fun markEnded() {
        current = null
        fromTelecom = false
        listener?.onEnded()
    }

    private fun endCall(context: Context): Boolean {
        if (!canAnswerPhone(context)) return false
        return try {
            context.getSystemService(TelecomManager::class.java)?.endCall()
            markEnded()
            true
        } catch (e: Exception) {
            Log.w(TAG, "End call failed: ${e.message}")
            false
        }
    }

    private fun canReadPhone(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            context.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) ==
            PackageManager.PERMISSION_GRANTED

    private fun canAnswerPhone(context: Context): Boolean {
        val permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Manifest.permission.ANSWER_PHONE_CALLS
        } else {
            Manifest.permission.CALL_PHONE
        }
        return context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
    }

    /** Sends a call action. Android 14 also needs the background start opt-in. */
    private fun send(context: Context, intent: PendingIntent): Boolean {
        if (Build.VERSION.SDK_INT >= 34) {
            try {
                val options = ActivityOptions.makeBasic()
                    .setPendingIntentBackgroundActivityStartMode(
                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                    )
                    .toBundle()
                intent.send(context, 0, null, null, null, null, options)
                return true
            } catch (e: Exception) {
                Log.w(TAG, "Intent send with options failed: ${e.message}")
            }
        }
        return try {
            intent.send()
            true
        } catch (e: PendingIntent.CanceledException) {
            false
        }
    }

    private fun actionOf(actions: Array<Notification.Action>, vararg words: String): PendingIntent? {
        for (action in actions) {
            val title = action.title?.toString()?.lowercase() ?: continue
            if (words.any { title.contains(it) }) return action.actionIntent
        }
        return null
    }

    /** Matches the whole title, so "Mute" does not match "Muted by app". */
    private fun actionOfExact(actions: Array<Notification.Action>, word: String): PendingIntent? {
        for (action in actions) {
            val title = action.title?.toString()?.trim()?.lowercase() ?: continue
            if (title == word) return action.actionIntent
        }
        return null
    }

    /** Reads hidden CallStyle extras such as android.answerIntent. */
    private fun extraIntent(extras: Bundle?, vararg words: String): PendingIntent? {
        extras ?: return null
        for (key in extras.keySet()) {
            val lower = key.lowercase()
            if (words.none { lower.contains(it) }) continue
            val value = try {
                @Suppress("DEPRECATION")
                extras.get(key)
            } catch (e: Exception) {
                null
            }
            (value as? PendingIntent)?.let { return it }
        }
        return null
    }

    private fun avatarOf(context: Context, raw: Any?): Bitmap? =
        iconBitmap(context, raw as? Icon)

    private fun iconBitmap(context: Context, icon: Icon?): Bitmap? {
        if (icon == null) return null
        return try {
            MessageManager.drawableToBitmap(icon.loadDrawable(context))
        } catch (e: Exception) {
            null
        }
    }

    private fun isNumber(value: String): Boolean {
        if (value.isBlank()) return false
        val digits = value.count { it.isDigit() }
        return digits >= 5 && value.all { it.isDigit() || it == '+' || it == ' ' || it == '-' || it == '(' || it == ')' }
    }

    /** Finds the contact name and photo for a phone number. */
    private fun lookupContact(context: Context, number: String): Pair<String, Bitmap?>? {
        if (context.checkSelfPermission(Manifest.permission.READ_CONTACTS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return null
        }
        val key = number.filter { it.isDigit() || it == '+' }
        synchronized(contactCache) {
            if (contactCache.containsKey(key)) return contactCache[key]
        }
        var cursor: android.database.Cursor? = null
        var result: Pair<String, Bitmap?>? = null
        try {
            val uri = Uri.withAppendedPath(
                ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
                Uri.encode(number)
            )
            cursor = context.contentResolver.query(
                uri,
                arrayOf(
                    ContactsContract.PhoneLookup.DISPLAY_NAME,
                    ContactsContract.PhoneLookup.PHOTO_THUMBNAIL_URI
                ),
                null,
                null,
                null
            )
            if (cursor != null && cursor.moveToFirst()) {
                val name = cursor.getString(0)?.trim().orEmpty()
                var photo: Bitmap? = null
                if (!cursor.isNull(1)) {
                    val photoUri = cursor.getString(1)
                    photo = try {
                        context.contentResolver.openInputStream(Uri.parse(photoUri))
                            ?.use { BitmapFactory.decodeStream(it) }
                    } catch (e: Exception) {
                        null
                    }
                }
                if (name.isNotEmpty()) result = name to photo
            }
        } catch (e: Exception) {
            Log.w(TAG, "Contact lookup failed: ${e.message}")
        } finally {
            try {
                cursor?.close()
            } catch (e: Exception) {
                // Nothing to do.
            }
        }
        synchronized(contactCache) { contactCache[key] = result }
        return result
    }

    private fun isCallApp(pkg: String): Boolean =
        pkg == "com.whatsapp" || pkg == "com.whatsapp.w4b" ||
            pkg == "com.instagram.android" || pkg.contains("dialer") ||
            pkg.contains("telecom") || pkg.contains("incallui") ||
            pkg.contains("phone") || pkg.contains("skype") ||
            pkg.contains("viber") || pkg.contains("telegram")

    private fun appOf(pkg: String): String? = when {
        pkg == "com.whatsapp" || pkg == "com.whatsapp.w4b" -> "whatsapp"
        pkg == "com.instagram.android" -> "instagram"
        pkg.contains("dialer") || pkg.contains("telecom") || pkg.contains("incallui") ||
            pkg.contains("phone") -> "phone"
        else -> null
    }
}
