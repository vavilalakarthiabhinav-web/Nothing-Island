package com.buffy.dynamicisland

import android.content.Context

/** Calibration values, gesture style and module toggles, saved so they stay put. */
class IslandPrefs(context: Context) {

    private val prefs = context.getSharedPreferences("island_calibration", Context.MODE_PRIVATE)

    private fun flag(key: String): Boolean = prefs.getBoolean(key, true)

    private fun setFlag(key: String, value: Boolean) {
        prefs.edit().putBoolean(key, value).apply()
    }

    var yOffset: Int
        get() = prefs.getInt("y_offset", 8)
        set(value) = prefs.edit().putInt("y_offset", value).apply()

    var xOffset: Int
        get() = prefs.getInt("x_offset", 0)
        set(value) = prefs.edit().putInt("x_offset", value).apply()

    var compactWidth: Int
        get() = prefs.getInt("compact_width", 118)
        set(value) = prefs.edit().putInt("compact_width", value).apply()

    var compactHeight: Int
        get() = prefs.getInt("compact_height", 34)
        set(value) = prefs.edit().putInt("compact_height", value).apply()

    /** 0 = tap to expand (Android default), 1 = iOS native (tap opens the app). */
    var gestureStyle: Int
        get() = prefs.getInt("gesture_style", 0)
        set(value) = prefs.edit().putInt("gesture_style", value).apply()

    var whatsappPopups: Boolean
        get() = flag("whatsapp_popups")
        set(value) = setFlag("whatsapp_popups", value)

    var instagramPopups: Boolean
        get() = flag("instagram_popups")
        set(value) = setFlag("instagram_popups", value)

    var mediaEnabled: Boolean
        get() = flag("media_enabled")
        set(value) = setFlag("media_enabled", value)

    var chargingEnabled: Boolean
        get() = flag("charging_enabled")
        set(value) = setFlag("charging_enabled", value)

    var bluetoothEnabled: Boolean
        get() = flag("bluetooth_enabled")
        set(value) = setFlag("bluetooth_enabled", value)

    var timerEnabled: Boolean
        get() = flag("timer_enabled")
        set(value) = setFlag("timer_enabled", value)

    var glimpsesEnabled: Boolean
        get() = flag("glimpses_enabled")
        set(value) = setFlag("glimpses_enabled", value)

    var quickCallsEnabled: Boolean
        get() = flag("quick_calls_enabled")
        set(value) = setFlag("quick_calls_enabled", value)

    var smartHideEnabled: Boolean
        get() = flag("smart_hide_enabled")
        set(value) = setFlag("smart_hide_enabled", value)

    var callsEnabled: Boolean
        get() = flag("calls_enabled")
        set(value) = setFlag("calls_enabled", value)

    var shazamEnabled: Boolean
        get() = flag("shazam_enabled")
        set(value) = setFlag("shazam_enabled", value)

    var alarmsEnabled: Boolean
        get() = flag("alarms_enabled")
        set(value) = setFlag("alarms_enabled", value)

    var stopwatchEnabled: Boolean
        get() = flag("stopwatch_enabled")
        set(value) = setFlag("stopwatch_enabled", value)

    var workoutsEnabled: Boolean
        get() = flag("workouts_enabled")
        set(value) = setFlag("workouts_enabled", value)

    var ridesEnabled: Boolean
        get() = flag("rides_enabled")
        set(value) = setFlag("rides_enabled", value)

    var sportsEnabled: Boolean
        get() = flag("sports_enabled")
        set(value) = setFlag("sports_enabled", value)

    var filesEnabled: Boolean
        get() = flag("files_enabled")
        set(value) = setFlag("files_enabled", value)

    var screenRecordingEnabled: Boolean
        get() = flag("screen_recording_enabled")
        set(value) = setFlag("screen_recording_enabled", value)

    var privacyEnabled: Boolean
        get() = flag("privacy_enabled")
        set(value) = setFlag("privacy_enabled", value)

    var pinnedEnabled: Boolean
        get() = flag("pinned_enabled")
        set(value) = setFlag("pinned_enabled", value)

    // Last used utility values, so the app screen can show them again.
    var restSeconds: Int
        get() = prefs.getInt("rest_seconds", 60)
        set(value) = prefs.edit().putInt("rest_seconds", value).apply()

    var parkingNote: String
        get() = prefs.getString("parking_note", "") ?: ""
        set(value) = prefs.edit().putString("parking_note", value).apply()

    var pinnedNote: String
        get() = prefs.getString("pinned_note", "") ?: ""
        set(value) = prefs.edit().putString("pinned_note", value).apply()
}
