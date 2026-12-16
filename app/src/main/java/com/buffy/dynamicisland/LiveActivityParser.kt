package com.buffy.dynamicisland

import android.app.Notification
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.service.notification.StatusBarNotification
import android.util.Log

/**
 * Reads ongoing notifications from rides, deliveries, live sports and flights.
 * The parsed text is intentionally defensive: brand apps change wording a lot.
 */
object LiveActivityParser {

    private const val TAG = "LiveParser"

    data class Item(
        val key: String,
        val pkg: String,
        val provider: String,
        val icon: Bitmap?,
        val status: String,
        val detail: String,
        val badge: String,
        val progress: Float,
        val kind: String
    )

    var ride: Item? = null
        private set
    var score: Item? = null
        private set

    var onChange: (() -> Unit)? = null

    private val etaPattern = Regex(
        """(\d{1,3})\s*(?:min|mins|minute|minutes)\b""",
        RegexOption.IGNORE_CASE
    )
    private val clockPattern = Regex("""\b\d{1,2}:\d{2}\s?(?:am|pm)?\b""", RegexOption.IGNORE_CASE)
    private val scorePattern = Regex("""\b[A-Z]{0,3}\s?\d{1,3}\s*[-/:]\s*\d{1,3}(?:\s*[-/]\s*\d{1,3})?\b""")
    private val travelPattern = Regex(
        """\b(gate|terminal|boarding|delayed|on time|departed|arrived|cancelled|check-in)\b""",
        RegexOption.IGNORE_CASE
    )
    private val scoreWords = Regex(
        """\b(vs|v\.|won|win|lead|trail|wicket|over|innings|goal|score|final|half)\b""",
        RegexOption.IGNORE_CASE
    )

    /** Returns true when the notification is a rides / sports / flight card. */
    fun handle(context: Context, sbn: StatusBarNotification): Boolean {
        val notification = sbn.notification ?: return false
        val pkg = sbn.packageName
        val extras = notification.extras ?: return false
        val ongoing = notification.flags and Notification.FLAG_ONGOING_EVENT != 0
        if (!ongoing) return false

        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        val big = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim().orEmpty()
        val sub = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()?.trim().orEmpty()
        val all = listOf(title, text, big, sub).filter { it.isNotBlank() }.joinToString(" ")
        if (all.isBlank()) return false

        val max = extras.getInt(Notification.EXTRA_PROGRESS_MAX, 0)
        val value = extras.getInt(Notification.EXTRA_PROGRESS, 0)
        val progress = if (max > 0) (value.toFloat() / max).coerceIn(0f, 1f) else -1f
        val icon = notification.largeIcon

        val provider = providerFor(pkg)
        if (provider != null && pkg in RIDES) {
            val eta = etaPattern.find(all)?.groupValues?.getOrNull(1)?.let { "$it min" }
                ?: clockPattern.find(all)?.value?.trim()
                ?: ""
            ride = Item(
                key = sbn.key,
                pkg = pkg,
                provider = provider,
                icon = icon,
                status = title.ifBlank { "$provider activity" },
                detail = listOf(text, big, sub)
                    .firstOrNull { it.isNotBlank() && it != title }
                    .orEmpty(),
                badge = eta.ifBlank { if (progress >= 0f) "${(progress * 100).toInt()}%" else "Live" },
                progress = progress,
                kind = KIND_RIDE
            )
            onChange?.invoke()
            return true
        }

        if (pkg in SPORTS || (scorePattern.containsMatchIn(all) && scoreWords.containsMatchIn(all))) {
            val badge = scorePattern.find(all)?.value?.trim().orEmpty()
            if (badge.isNotEmpty() || pkg in SPORTS) {
                score = Item(
                    key = sbn.key,
                    pkg = pkg,
                    provider = provider ?: "Live score",
                    icon = icon,
                    status = title.ifBlank { "Live" },
                    detail = listOf(text, big, sub)
                        .firstOrNull { it.isNotBlank() }
                        .orEmpty(),
                    badge = badge.ifBlank { "Live" },
                    progress = -1f,
                    kind = KIND_SCORE
                )
                onChange?.invoke()
                return true
            }
        }

        if (travelPattern.containsMatchIn(all) &&
            (pkg in TRAVEL || listOf("flight", "airline", "airways", "indigo", "rail").any {
                pkg.contains(it, ignoreCase = true)
            })
        ) {
            score = Item(
                key = sbn.key,
                pkg = pkg,
                provider = provider ?: "Trip",
                icon = icon,
                status = title.ifBlank { "Trip update" },
                detail = listOf(text, big, sub)
                    .firstOrNull { it.isNotBlank() }
                    .orEmpty(),
                badge = travelPattern.find(all)?.value.orEmpty(),
                progress = -1f,
                kind = KIND_SCORE
            )
            onChange?.invoke()
            return true
        }
        return false
    }

    fun handleRemoved(key: String) {
        var changed = false
        if (ride?.key == key) {
            ride = null
            changed = true
        }
        if (score?.key == key) {
            score = null
            changed = true
        }
        if (changed) onChange?.invoke()
    }

    fun open(context: Context, pkg: String) {
        try {
            val intent = context.packageManager.getLaunchIntentForPackage(pkg) ?: return
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        } catch (e: Exception) {
            Log.w(TAG, "Open failed: ${e.message}")
        }
    }

    private fun providerFor(pkg: String): String? = when (pkg) {
        "com.ubercab", "com.ubercab.eats" -> "Uber"
        "com.olacabs.customer" -> "Ola"
        "com.rapido.passenger" -> "Rapido"
        "com.application.zomato" -> "Zomato"
        "in.swiggy.android" -> "Swiggy"
        "com.grofers.customerapp" -> "Blinkit"
        "com.zeptoconsumerapp" -> "Zepto"
        "in.amazon.mShop.android.shopping" -> "Amazon"
        "com.flipkart.android" -> "Flipkart"
        "com.lyft.android" -> "Lyft"
        "com.dd.doordash" -> "DoorDash"
        "com.cricbuzz.android" -> "Cricbuzz"
        "com.espn.score_center" -> "ESPN"
        "com.flashscore" -> "Flashscore"
        else -> null
    }

    const val KIND_RIDE = "ride"
    const val KIND_SCORE = "score"

    private val RIDES = setOf(
        "com.ubercab", "com.ubercab.eats", "com.olacabs.customer",
        "com.rapido.passenger", "com.application.zomato", "in.swiggy.android",
        "com.grofers.customerapp", "com.zeptoconsumerapp",
        "in.amazon.mShop.android.shopping", "com.flipkart.android",
        "com.lyft.android", "com.dd.doordash"
    )

    private val SPORTS = setOf(
        "com.cricbuzz.android", "com.espn.score_center", "com.flashscore",
        "com.google.android.googlequicksearchbox"
    )

    private val TRAVEL = setOf(
        "com.goindigo.android", "com.airindia.android", "com.united.mobile",
        "com.delta.mobile.android", "com.emirates", "com.qatarairways"
    )
}
