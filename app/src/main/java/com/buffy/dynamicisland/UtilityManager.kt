package com.buffy.dynamicisland

/**
 * The three built-in island tools: gym rest, parking timer and pinned note.
 * They do not need a notification or another app.
 */
object UtilityManager {

    const val KIND_REST = "rest"
    const val KIND_PARKING = "parking"
    const val KIND_PINNED = "pinned"

    var kind: String? = null
        private set

    var label: String = ""
        private set

    var note: String = ""
        private set

    private var endMillis = 0L
    private var pausedLeft = 0L
    private var paused = false

    var onChange: (() -> Unit)? = null

    val active: Boolean
        get() = kind != null

    val timerRunning: Boolean
        get() = kind == KIND_REST || kind == KIND_PARKING

    fun startRest(seconds: Int, restLabel: String = "Gym rest") {
        kind = KIND_REST
        label = restLabel
        note = ""
        endMillis = System.currentTimeMillis() + seconds * 1000L
        paused = false
        pausedLeft = 0L
        onChange?.invoke()
    }

    fun startParking(minutes: Int, spot: String) {
        kind = KIND_PARKING
        label = "Parking"
        note = spot
        endMillis = System.currentTimeMillis() + minutes * 60_000L
        paused = false
        pausedLeft = 0L
        onChange?.invoke()
    }

    fun addTime(seconds: Int) {
        if (!timerRunning) return
        endMillis += seconds * 1000L
        onChange?.invoke()
    }

    fun pin(text: String) {
        kind = KIND_PINNED
        label = "Pinned note"
        note = text
        endMillis = 0L
        paused = false
        onChange?.invoke()
    }

    fun unpin() {
        if (kind == KIND_PINNED) clear()
    }

    fun togglePause() {
        if (!timerRunning) return
        if (paused) {
            endMillis = System.currentTimeMillis() + pausedLeft
            paused = false
        } else {
            pausedLeft = remainingMillis()
            paused = true
        }
        onChange?.invoke()
    }

    fun clear() {
        kind = null
        label = ""
        note = ""
        endMillis = 0L
        pausedLeft = 0L
        paused = false
        onChange?.invoke()
    }

    fun isPaused(): Boolean = paused

    fun remainingMillis(): Long {
        if (!timerRunning) return 0L
        if (paused) return pausedLeft.coerceAtLeast(0L)
        return (endMillis - System.currentTimeMillis()).coerceAtLeast(0L)
    }

    fun isFinished(): Boolean = timerRunning && !paused && remainingMillis() == 0L
}
