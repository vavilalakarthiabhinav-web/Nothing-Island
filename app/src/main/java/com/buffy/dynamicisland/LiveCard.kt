package com.buffy.dynamicisland

import android.graphics.Bitmap

/** One pill button inside the expanded live card. */
data class LiveAction(
    val label: String,
    val color: Int,
    val filled: Boolean = false
)

/**
 * Everything a live activity needs to draw itself. One card layout serves
 * Shazam, alarms, stopwatch, workouts, rides, scores, transfers, screen
 * recording, pinned notes and the built-in utilities.
 */
data class LiveCard(
    val iconRes: Int = 0,
    val icon: Bitmap? = null,
    val accent: Int,
    val label: String,
    val title: String,
    val subtitle: String,
    val value: String,
    val progress: Float = -2f,
    val actions: List<LiveAction> = emptyList()
)
