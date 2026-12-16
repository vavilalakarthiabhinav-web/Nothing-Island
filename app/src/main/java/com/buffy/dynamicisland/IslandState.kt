package com.buffy.dynamicisland

/**
 * The island can be in only one of these states at a time.
 *
 * Priority order, highest first (as the user asked):
 * incoming call > ongoing call > ringing alarm > temporary pop-ins (messages,
 * charging, bluetooth, glimpse, quick call) > screen recording >
 * timer / stopwatch / gym and parking timer > rides and deliveries > maps >
 * media and Shazam listening > workouts > live sports and flights >
 * file transfer progress > torch > pinned note > personal hotspot > standby.
 *
 * Hotspot and standby are the lowest states on purpose: they must never block
 * another feature and never win over a running card.
 */
enum class IslandState(val priority: Int) {
    HIDDEN(0),
    HOTSPOT(1),
    HOTSPOT_EXPANDED(1),
    STANDBY(1),
    PINNED(2),
    PINNED_EXPANDED(2),
    TORCH(3),
    TORCH_EXPANDED(3),
    FILE(4),
    FILE_EXPANDED(4),
    SCORE(5),
    SCORE_EXPANDED(5),
    WORKOUT(6),
    WORKOUT_EXPANDED(6),
    COMPACT(7),
    EXPANDED(7),
    SHAZAM(7),
    SHAZAM_EXPANDED(8),
    MAP(8),
    MAP_EXPANDED(8),
    RIDE(9),
    RIDE_EXPANDED(9),
    TIMER(10),
    TIMER_EXPANDED(10),
    STOPWATCH(10),
    STOPWATCH_EXPANDED(10),
    SCREENREC(11),
    SCREENREC_EXPANDED(11),
    POPIN(12),
    RINGER(12),
    QUICK_CALL(12),
    MESSAGE_COUNT(12),
    MESSAGE(13),
    MESSAGE_EXPANDED(14),
    ALARM(15),
    ALARM_EXPANDED(15),
    CALL_ONGOING(16),
    CALL_ONGOING_EXPANDED(17),
    CALL_INCOMING(18)
}

/**
 * Keeps one request per module (media, charging, bluetooth, messages, calls,
 * quick calls, hotspot, torch, timer, maps, alarms, rides, ...) and always
 * shows the request with the highest priority. When a pop-in ends, the island
 * goes back to the state that is still requested, so animations never overlap.
 */
class IslandStateManager(private val onChange: (IslandState, String?) -> Unit) {

    private class Request(val state: IslandState, val kind: String?)

    private val requests = LinkedHashMap<String, Request>()

    private var lastState = IslandState.HIDDEN
    private var lastKind: String? = null

    @Synchronized
    fun request(key: String, state: IslandState, kind: String? = null) {
        if (state == IslandState.HIDDEN) {
            requests.remove(key)
        } else {
            val old = requests[key]
            // Same request: do not publish again. This stops any refresh loop.
            if (old != null && old.state == state && old.kind == kind) return
            requests[key] = Request(state, kind)
        }
        publish()
    }

    @Synchronized
    fun clear(key: String) {
        if (requests.remove(key) != null) publish()
    }

    @Synchronized
    fun clearAll() {
        if (requests.isEmpty()) return
        requests.clear()
        publish()
    }

    @Synchronized
    fun current(key: String): IslandState? = requests[key]?.state

    private fun publish() {
        val top = requests.values.maxByOrNull { it.state.priority }
        val state = top?.state ?: IslandState.HIDDEN
        val kind = top?.kind
        if (state == lastState && kind == lastKind) return
        lastState = state
        lastKind = kind
        onChange(state, kind)
    }
}
