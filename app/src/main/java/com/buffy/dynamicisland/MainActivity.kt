package com.buffy.dynamicisland

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.database.Cursor
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.ContactsContract
import android.provider.Settings
import android.text.InputType
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import android.animation.ObjectAnimator
import android.animation.ValueAnimator

/** Nothing OS style companion app: setup, modules, design and utilities. */
class MainActivity : Activity() {

    private val bg = Color.parseColor("#000000")
    private val cardBg = Color.parseColor("#111113")
    private val border = Color.parseColor("#222226")
    private val fg = Color.parseColor("#FFFFFF")
    private val dim = Color.parseColor("#8E8E93")
    private val good = Color.parseColor("#30D158")
    private val warn = Color.parseColor("#FF9F0A")
    private val red = Color.parseColor("#D71921")

    private lateinit var prefs: IslandPrefs
    private lateinit var shell: FrameLayout
    private lateinit var tabBar: LinearLayout
    private lateinit var statusPill: TextView
    private lateinit var contactsBox: LinearLayout
    private val cards = mutableListOf<() -> Unit>()
    private var tabIndex = 0
    private var pulse: ObjectAnimator? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = IslandPrefs(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
        }
        root.addView(header())

        shell = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            )
        }
        root.addView(shell)

        root.addView(bottomNav())
        setContentView(root)
        showTab(0)
    }

    override fun onResume() {
        super.onResume()
        cards.forEach { it() }
        renderContacts()
        updateStatus()
    }

    private fun island(): IslandService? = IslandService.instance

    private fun needService() {
        Toast.makeText(this, "Turn on Accessibility first", Toast.LENGTH_LONG).show()
    }

    // ------------------------------------------------------------- header

    private fun header(): LinearLayout {
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
            setPadding(dp(20), dp(22), dp(20), dp(10))
        }

        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        top.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_logo)
            scaleType = ImageView.ScaleType.FIT_CENTER
            background = pillBackground(Color.BLACK, border)
            setPadding(dp(1), dp(1), dp(1), dp(1))
            clipToOutline = false
            layoutParams = LinearLayout.LayoutParams(dp(86), dp(72)).apply {
                rightMargin = dp(14)
            }
        })

        val titles = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        titles.addView(TextView(this).apply {
            text = "Nothing-Island"
            setTextColor(fg)
            textSize = 23f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        })
        titles.addView(TextView(this).apply {
            text = "NOTHING OS COMPANION"
            setTextColor(dim)
            textSize = 10f
            letterSpacing = 0.18f
            setPadding(0, dp(2), 0, 0)
        })
        top.addView(titles)

        statusPill = TextView(this).apply {
            text = "Setup Required"
            setTextColor(warn)
            textSize = 11f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            background = pillBackground(Color.parseColor("#1A1A1C"), border)
            setPadding(dp(12), dp(7), dp(12), dp(7))
            isClickable = true
            setOnClickListener { showTab(3) }
        }
        top.addView(statusPill)
        wrap.addView(top)

        wrap.addView(TextView(this).apply {
            text = "PREVIEW ISLAND"
            setTextColor(dim)
            textSize = 10f
            letterSpacing = 0.16f
            setPadding(0, dp(20), 0, dp(8))
        })

        val scroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
        }
        val chips = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        listOf(
            "Spotify" to "spotify",
            "Incoming Call" to "call",
            "Uber ETA" to "uber",
            "Charging" to "charging",
            "Shazam" to "shazam"
        ).forEach { (label, key) ->
            chips.addView(chip(label) { island()?.preview(key) ?: needService() })
        }
        scroll.addView(chips)
        wrap.addView(scroll)
        return wrap
    }

    private fun bottomNav(): LinearLayout {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Color.parseColor("#0A0A0B"))
            setPadding(dp(8), dp(8), dp(8), dp(12))
        }
        listOf("Home", "Modules", "Design", "Setup").forEachIndexed { index, label ->
            bar.addView(TextView(this).apply {
                text = label
                textSize = 12f
                gravity = Gravity.CENTER
                setPadding(0, dp(10), 0, dp(10))
                isClickable = true
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                setOnClickListener { showTab(index) }
            }.also { tabBarLabel -> tabLabels.add(tabBarLabel) })
        }
        tabBar = bar
        return bar
    }

    private val tabLabels = ArrayList<TextView>()

    private fun showTab(index: Int) {
        tabIndex = index
        cards.clear()
        tabLabels.forEachIndexed { i, label ->
            label.setTextColor(if (i == index) red else dim)
            label.setTypeface(
                null,
                if (i == index) Typeface.BOLD else Typeface.NORMAL
            )
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(4), dp(20), dp(30))
            setBackgroundColor(bg)
        }
        when (index) {
            0 -> homeTab(content)
            1 -> modulesTab(content)
            2 -> designTab(content)
            else -> setupTab(content)
        }
        shell.removeAllViews()
        shell.addView(ScrollView(this).apply {
            setBackgroundColor(bg)
            isFillViewport = true
            addView(content)
        })
        updateStatus()
    }

    // --------------------------------------------------------------- tabs

    private fun homeTab(root: LinearLayout) {
        root.addView(sectionTitle("System health"))
        val checks = permissionChecks()
        val allGood = checks.all { it.second() }
        if (allGood) {
            root.addView(statusRow("All checks passed", "The island is ready", true) { })
        } else {
            checks.forEach { (item, granted) ->
                root.addView(statusRow(item.name, item.detail, granted()) {
                    item.action.invoke()
                })
            }
        }

        root.addView(sectionTitle("Live test previews"))
        root.addView(body("Tap a state to see it on the island for a few seconds."))
        listOf(
            "Spotify player" to "spotify",
            "Incoming call" to "call",
            "Uber ETA" to "uber",
            "Charging" to "charging",
            "Shazam match" to "shazam"
        ).forEach { (label, key) ->
            root.addView(button(label) { island()?.preview(key) ?: needService() })
        }

        root.addView(sectionTitle("Island Utilities"))
        root.addView(body("Three tools that work without another app."))

        root.addView(cardBox {
            addView(cardTitle("Gym Rest Counter"))
            addView(body("Start a rest countdown in the island. It vibrates when time is up."))
            addView(chipRow(listOf(
                "45s" to 45, "60s" to 60, "90s" to 90, "2m" to 120
            ).map { (label, seconds) -> label to { island()?.startRest(seconds) ?: needService() } }))
        })

        root.addView(cardBox {
            addView(cardTitle("Parking Timer"))
            addView(body("Pick a time. The island keeps the countdown and your spot note."))
            addView(chipRow(listOf(
                "30m" to 30, "1h" to 60, "2h" to 120
            ).map { (label, minutes) -> label to { askParking(minutes) } }))
            addView(chip("Custom", { askCustomParking() }))
        })

        root.addView(cardBox {
            addView(cardTitle("Quick Pinned Note"))
            addView(body("Pin an OTP, a list or a reminder to the island."))
            val input = EditText(this@MainActivity).apply {
                hint = "B2 Pillar 4"
                setHintTextColor(dim)
                setTextColor(fg)
                textSize = 14f
                inputType = InputType.TYPE_CLASS_TEXT
                background = pillBackground(Color.parseColor("#1A1A1C"), border)
                setPadding(dp(14), dp(12), dp(14), dp(12))
                setText(prefs.pinnedNote)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(10) }
            }
            addView(input)
            val row = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(10) }
            }
            row.addView(chip("Pin to island") {
                val text = input.text?.toString()?.trim().orEmpty()
                if (text.isEmpty()) {
                    Toast.makeText(this@MainActivity, "Type a note first", Toast.LENGTH_SHORT).show()
                    return@chip
                }
                prefs.pinnedNote = text
                island()?.pinNote(text) ?: needService()
            })
            row.addView(chip("Unpin") {
                UtilityManager.unpin()
                Toast.makeText(this@MainActivity, "Unpinned", Toast.LENGTH_SHORT).show()
            })
            addView(row)
        })
    }

    private fun modulesTab(root: LinearLayout) {
        root.addView(sectionTitle("Modules"))
        root.addView(body("Every module sleeps when its switch is off."))

        root.addView(groupTitle("Calls and messages"))
        root.addView(switchCard("Calls", "Incoming and ongoing call cards", prefs.callsEnabled) {
            prefs.callsEnabled = it
        })
        root.addView(switchCard("WhatsApp messages", "Multi-line chat preview and reply", prefs.whatsappPopups) {
            prefs.whatsappPopups = it
        })
        root.addView(switchCard("Instagram messages", "Multi-line chat preview and reply", prefs.instagramPopups) {
            prefs.instagramPopups = it
        })

        root.addView(groupTitle("Media and recognition"))
        root.addView(switchCard("Media player", "Spotify, YouTube Music and others", prefs.mediaEnabled) {
            prefs.mediaEnabled = it
        })
        root.addView(switchCard("Shazam", "Listening wave, then the song card", prefs.shazamEnabled) {
            prefs.shazamEnabled = it
        })

        root.addView(groupTitle("Timers, alarms and workouts"))
        root.addView(switchCard("Clock timer", "Live countdown with pause and cancel", prefs.timerEnabled) {
            prefs.timerEnabled = it
        })
        root.addView(switchCard("Stopwatch", "Counting up with lap and reset", prefs.stopwatchEnabled) {
            prefs.stopwatchEnabled = it
        })
        root.addView(switchCard("Ringing alarms", "Snooze and dismiss buttons", prefs.alarmsEnabled) {
            prefs.alarmsEnabled = it
        })
        root.addView(switchCard("Workouts", "Strava, Fit, Health and Nothing X", prefs.workoutsEnabled) {
            prefs.workoutsEnabled = it
        })

        root.addView(groupTitle("Rides, sports and travel"))
        root.addView(switchCard("Rides and deliveries", "Uber, Ola, Zomato, Swiggy and more", prefs.ridesEnabled) {
            prefs.ridesEnabled = it
        })
        root.addView(switchCard("Sports and flights", "Live score or gate status", prefs.sportsEnabled) {
            prefs.sportsEnabled = it
        })

        root.addView(groupTitle("System"))
        root.addView(switchCard("Screen recording", "Red dot and live timer", prefs.screenRecordingEnabled) {
            prefs.screenRecordingEnabled = it
        })
        root.addView(switchCard("File transfer progress", "Quick Share, Chrome and downloads", prefs.filesEnabled) {
            prefs.filesEnabled = it
        })
        root.addView(switchCard("Privacy dots", "Green camera and orange microphone dots", prefs.privacyEnabled) {
            prefs.privacyEnabled = it
        })
        root.addView(switchCard("Charging", "Battery pop-in when you plug in", prefs.chargingEnabled) {
            prefs.chargingEnabled = it
        })
        root.addView(switchCard("Bluetooth", "Earbuds pop-in when they connect", prefs.bluetoothEnabled) {
            prefs.bluetoothEnabled = it
        })
        root.addView(switchCard("System glimpses", "Do Not Disturb, flashlight and low battery", prefs.glimpsesEnabled) {
            prefs.glimpsesEnabled = it
        })
        root.addView(switchCard("Pinned note", "Keep a short note in the island", prefs.pinnedEnabled) {
            prefs.pinnedEnabled = it
        })
        root.addView(switchCard("Quick calls", "Long-press or swipe up for contacts", prefs.quickCallsEnabled) {
            prefs.quickCallsEnabled = it
        })
        root.addView(body("Maps, torch and Personal Hotspot follow the system and need no switch."))
    }

    private fun designTab(root: LinearLayout) {
        root.addView(sectionTitle("Design and gestures"))
        root.addView(body("Move the island until the black pill hides the camera hole. Changes save at once."))

        root.addView(groupTitle("Calibration"))
        root.addView(slider("Y offset", 0, 80, prefs.yOffset) { prefs.yOffset = it })
        root.addView(slider("X offset", -80, 80, prefs.xOffset) { prefs.xOffset = it })
        root.addView(slider("Compact width", 70, 220, prefs.compactWidth) { prefs.compactWidth = it })
        root.addView(slider("Compact height", 24, 70, prefs.compactHeight) { prefs.compactHeight = it })

        root.addView(groupTitle("Gesture style"))
        root.addView(body("Tap-to-expand is the Android default. iOS native opens the app on a tap and expands on a hold."))
        root.addView(segmented())

        root.addView(groupTitle("Visibility"))
        root.addView(switchCard(
            "Landscape auto-hide",
            "Hide the island over fullscreen video in landscape",
            prefs.smartHideEnabled
        ) { prefs.smartHideEnabled = it })
        root.addView(infoRow("Control Center auto-hide", "Always on. The island steps aside for the shade."))
        root.addView(infoRow("Swipes", "Swipe sideways to cycle activities or park them in Standby."))
    }

    private fun setupTab(root: LinearLayout) {
        root.addView(sectionTitle("Setup and fixes"))

        root.addView(groupTitle("Permissions"))
        permissionChecks().forEach { (item, granted) ->
            root.addView(statusRow(item.name, item.detail, granted()) { item.action.invoke() })
        }

        root.addView(groupTitle("Stop double popups"))
        root.addView(body(
            "The island shows the call or message first. Android can show its own " +
                "banner below it. In each app, open Incoming calls and Messages, then " +
                "turn off \"Pop on screen\"."
        ))
        root.addView(button("Phone notification settings") {
            openNotificationSettings(defaultDialerPackage() ?: packageName)
        })
        root.addView(button("WhatsApp notification settings") {
            openNotificationSettings("com.whatsapp")
        })
        root.addView(button("Instagram notification settings") {
            openNotificationSettings("com.instagram.android")
        })

        root.addView(groupTitle("Battery"))
        root.addView(body("Unrestricted battery keeps the island alive when the screen is off."))
        root.addView(button(if (isBatteryFree()) "Battery already unrestricted" else "Allow unrestricted battery") {
            askBattery()
        })

        root.addView(groupTitle("Quick contacts"))
        root.addView(body("Pick up to 4 contacts for the island bar."))
        contactsBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(contactsBox)
        root.addView(button("Add contact") { pickContact() })
        renderContacts()
    }

    // ---------------------------------------------------------- components

    private data class PermissionItem(
        val name: String,
        val detail: String,
        val action: () -> Unit
    )

    private fun permissionChecks(): List<Pair<PermissionItem, () -> Boolean>> = listOf(
        PermissionItem("Accessibility", "Draws the island over other apps") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        } to { isAccessibilityOn() },
        PermissionItem("Notification access", "Reads music, messages and calls") {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        } to { isNotificationAccessOn() },
        PermissionItem("Bluetooth", "Shows earbuds when they connect") { askBluetooth() } to { isBluetoothOn() },
        PermissionItem("Phone and contacts", "Answers calls and calls your contacts") { askPhone() } to { isPhoneReady() },
        PermissionItem("Camera", "Flashlight pop-in and brightness") { askCamera() } to { isCameraOn() },
        PermissionItem("Battery", "Keeps the island running") { askBattery() } to { isBatteryFree() }
    )

    private fun statusRow(title: String, subtitle: String, ok: Boolean, onClick: () -> Unit): View {
        val row = cardBox {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            setOnClickListener { onClick() }
        }
        val dot = View(this).apply {
            background = dotDrawable(if (ok) good else warn)
            layoutParams = LinearLayout.LayoutParams(dp(8), dp(8)).apply { rightMargin = dp(12) }
        }
        row.addView(dot)

        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        texts.addView(TextView(this).apply {
            text = title
            setTextColor(if (ok) fg else fg)
            textSize = 14f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        })
        texts.addView(TextView(this).apply {
            text = subtitle
            setTextColor(dim)
            textSize = 11f
            setPadding(0, dp(2), 0, 0)
        })
        row.addView(texts)

        row.addView(TextView(this).apply {
            text = if (ok) "ON" else "FIX"
            setTextColor(if (ok) good else warn)
            textSize = 11f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            letterSpacing = 0.08f
        })
        return row
    }

    private fun switchCard(
        title: String,
        subtitle: String,
        checked: Boolean,
        onChange: (Boolean) -> Unit
    ): LinearLayout {
        val card = cardBox {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(13), dp(10), dp(13))
        }
        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        texts.addView(TextView(this).apply {
            text = title
            setTextColor(fg)
            textSize = 14f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        })
        texts.addView(TextView(this).apply {
            text = subtitle
            setTextColor(dim)
            textSize = 11f
            setPadding(0, dp(3), 0, 0)
        })
        card.addView(texts)
        card.addView(Switch(this).apply {
            isChecked = checked
            setOnCheckedChangeListener { _: CompoundButton, on: Boolean -> onChange(on) }
        })
        return card
    }

    private fun infoRow(title: String, subtitle: String): LinearLayout {
        val row = cardBox {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(13), dp(16), dp(13))
        }
        row.addView(TextView(this).apply {
            text = title
            setTextColor(fg)
            textSize = 14f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        })
        row.addView(TextView(this).apply {
            text = subtitle
            setTextColor(dim)
            textSize = 11f
            setPadding(0, dp(3), 0, 0)
        })
        return row
    }

    private fun segmented(): LinearLayout {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = pillBackground(Color.parseColor("#111113"), border)
            setPadding(dp(4), dp(4), dp(4), dp(4))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        }
        val options = listOf("Tap to expand", "iOS native")
        val labels = ArrayList<TextView>()
        fun paint() {
            labels.forEachIndexed { index, label ->
                val active = prefs.gestureStyle == index
                label.setTextColor(if (active) fg else dim)
                label.background = if (active) pillBackground(Color.parseColor("#1E1E21"), null) else null
                label.setTypeface(null, if (active) Typeface.BOLD else Typeface.NORMAL)
            }
        }
        options.forEachIndexed { index, text ->
            val label = TextView(this).apply {
                this.text = text
                textSize = 12f
                gravity = Gravity.CENTER
                setPadding(0, dp(10), 0, dp(10))
                isClickable = true
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                setOnClickListener {
                    prefs.gestureStyle = index
                    paint()
                }
            }
            labels.add(label)
            box.addView(label)
        }
        paint()
        return box
    }

    private fun slider(
        title: String,
        min: Int,
        max: Int,
        value: Int,
        onValue: (Int) -> Unit
    ): LinearLayout {
        val item = cardBox {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(TextView(this).apply {
            text = title
            setTextColor(fg)
            textSize = 13f
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        val valueView = TextView(this).apply {
            text = value.toString()
            setTextColor(red)
            textSize = 13f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            fontFeatureSettings = "tnum"
        }
        header.addView(valueView)
        item.addView(header)

        item.addView(SeekBar(this).apply {
            this.min = 0
            this.max = max - min
            progress = (value - min).coerceIn(0, max - min)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    val real = min + progress
                    valueView.text = real.toString()
                    onValue(real)
                    island()?.onCalibrationChanged()
                }

                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
            })
        })
        return item
    }

    private fun button(text: String, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            this.text = text
            setTextColor(fg)
            textSize = 14f
            gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            background = pillBackground(cardBg, border)
            setPadding(dp(16), dp(14), dp(16), dp(14))
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }
    }

    private fun chip(text: String, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            this.text = text
            setTextColor(fg)
            textSize = 12f
            gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            background = pillBackground(cardBg, border)
            setPadding(dp(14), dp(9), dp(14), dp(9))
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                rightMargin = dp(8)
                topMargin = dp(8)
            }
        }
    }

    private fun chipRow(items: List<Pair<String, () -> Unit>>): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        items.forEach { (label, action) -> row.addView(chip(label, action)) }
        return row
    }

    private fun cardBox(build: LinearLayout.() -> Unit): LinearLayout {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = pillBackground(cardBg, border)
            setPadding(dp(16), dp(16), dp(16), dp(16))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        }
        box.build()
        return box
    }

    private fun cardTitle(text: String): TextView = TextView(this).apply {
        this.text = text
        setTextColor(fg)
        textSize = 15f
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    private fun sectionTitle(text: String): TextView = TextView(this).apply {
        this.text = text
        setTextColor(fg)
        textSize = 19f
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setPadding(0, dp(22), 0, dp(4))
    }

    private fun groupTitle(text: String): TextView = TextView(this).apply {
        this.text = text.uppercase()
        setTextColor(dim)
        textSize = 10f
        letterSpacing = 0.16f
        setPadding(0, dp(22), 0, 0)
    }

    private fun body(text: String): TextView = TextView(this).apply {
        this.text = text
        setTextColor(dim)
        textSize = 12f
        setLineSpacing(dp(4).toFloat(), 1f)
        setPadding(0, dp(6), 0, dp(2))
    }

    private fun pillBackground(color: Int, stroke: Int?): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(color)
            cornerRadius = dp(24).toFloat()
            if (stroke != null) setStroke(dp(1), stroke)
        }
    }

    private fun dotDrawable(color: Int): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(color)
    }

    private fun updateStatus() {
        if (!::statusPill.isInitialized) return
        val ready = isAccessibilityOn() && isNotificationAccessOn()
        statusPill.text = if (ready) "Active" else "Setup Required"
        statusPill.setTextColor(if (ready) good else warn)
        statusPill.background = pillBackground(Color.parseColor("#1A1A1C"), border)
        pulse?.cancel()
        pulse = null
        if (ready) {
            statusPill.alpha = 1f
            pulse = ObjectAnimator.ofFloat(statusPill, "alpha", 1f, 0.55f).apply {
                duration = 1200
                repeatCount = ValueAnimator.INFINITE
                repeatMode = ValueAnimator.REVERSE
                start()
            }
        } else {
            statusPill.alpha = 1f
        }
    }

    // ----------------------------------------------------------- permission

    private fun isAccessibilityOn(): Boolean {
        val enabled = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        val target = "$packageName/${IslandService::class.java.name}"
        return enabled.split(':').any { it.equals(target, ignoreCase = true) }
    }

    private fun isNotificationAccessOn(): Boolean {
        val component = ComponentName(this, MediaListenerService::class.java)
        val manager = getSystemService(NOTIFICATION_SERVICE) as android.app.NotificationManager
        return manager.isNotificationListenerAccessGranted(component)
    }

    private fun isBluetoothOn(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        return checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) ==
            PackageManager.PERMISSION_GRANTED
    }

    private fun isPhoneReady(): Boolean {
        return checkSelfPermission(Manifest.permission.CALL_PHONE) ==
            PackageManager.PERMISSION_GRANTED &&
            checkSelfPermission(Manifest.permission.READ_CONTACTS) ==
            PackageManager.PERMISSION_GRANTED &&
            checkSelfPermission(Manifest.permission.READ_PHONE_STATE) ==
            PackageManager.PERMISSION_GRANTED &&
            checkSelfPermission(Manifest.permission.ANSWER_PHONE_CALLS) ==
            PackageManager.PERMISSION_GRANTED
    }

    private fun isCameraOn(): Boolean =
        checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    private fun isBatteryFree(): Boolean {
        val power = getSystemService(POWER_SERVICE) as PowerManager
        return power.isIgnoringBatteryOptimizations(packageName)
    }

    private fun defaultDialerPackage(): String? = try {
        val telecom = getSystemService(TELECOM_SERVICE) as android.telecom.TelecomManager
        telecom.defaultDialerPackage
    } catch (e: Exception) {
        null
    }

    private fun openNotificationSettings(pkg: String) {
        try {
            startActivity(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, pkg)
            )
        } catch (e: Exception) {
            Toast.makeText(this, "Could not open settings", Toast.LENGTH_SHORT).show()
        }
    }

    private fun askBluetooth() {
        if (isBluetoothOn()) {
            Toast.makeText(this, "Bluetooth is already allowed", Toast.LENGTH_SHORT).show()
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), 41)
        }
    }

    private fun askPhone() {
        if (isPhoneReady()) {
            Toast.makeText(this, "Phone access is already allowed", Toast.LENGTH_SHORT).show()
            return
        }
        requestPermissions(
            arrayOf(
                Manifest.permission.CALL_PHONE,
                Manifest.permission.READ_CONTACTS,
                Manifest.permission.READ_PHONE_STATE,
                Manifest.permission.ANSWER_PHONE_CALLS
            ),
            42
        )
    }

    private fun askCamera() {
        if (isCameraOn()) {
            Toast.makeText(this, "Camera is already allowed", Toast.LENGTH_SHORT).show()
            return
        }
        requestPermissions(arrayOf(Manifest.permission.CAMERA), 43)
    }

    private fun askBattery() {
        if (isBatteryFree()) {
            Toast.makeText(this, "Battery is already unrestricted", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            startActivity(
                Intent(
                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:$packageName")
                )
            )
        } catch (e: Exception) {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        showTab(tabIndex)
    }

    // ------------------------------------------------------------- utilities

    private fun askParking(minutes: Int) {
        val input = EditText(this@MainActivity).apply {
            hint = "Spot note (optional)"
            setHintTextColor(dim)
            setText(prefs.parkingNote)
        }
        AlertDialog.Builder(this)
            .setTitle("Parking spot")
            .setView(input)
            .setPositiveButton("Start") { _, _ ->
                val note = input.text?.toString()?.trim().orEmpty()
                prefs.parkingNote = note
                island()?.startParking(minutes, note) ?: needService()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun askCustomParking() {
        val input = EditText(this@MainActivity).apply {
            hint = "Minutes"
            inputType = InputType.TYPE_CLASS_NUMBER
        }
        AlertDialog.Builder(this)
            .setTitle("Custom parking time")
            .setView(input)
            .setPositiveButton("Next") { _, _ ->
                val minutes = input.text?.toString()?.toIntOrNull() ?: 0
                if (minutes in 1..720) askParking(minutes) else
                    Toast.makeText(this, "Enter 1 to 720 minutes", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // --------------------------------------------------------- quick contacts

    private fun pickContact() {
        if (checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "Allow contact access first", Toast.LENGTH_LONG).show()
            askPhone()
            return
        }
        if (QuickCallManager.contacts(this).size >= 4) {
            Toast.makeText(this, "You already have 4 quick contacts", Toast.LENGTH_LONG).show()
            return
        }
        try {
            startActivityForResult(
                Intent(
                    Intent.ACTION_PICK,
                    ContactsContract.CommonDataKinds.Phone.CONTENT_URI
                ),
                101
            )
        } catch (e: Exception) {
            Toast.makeText(this, "No contacts app found", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != 101 || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        val found = readContact(uri) ?: return
        AlertDialog.Builder(this)
            .setTitle(found.first)
            .setItems(arrayOf("Phone call", "WhatsApp call")) { _, which ->
                val added = QuickCallManager.add(
                    this,
                    QuickCallManager.Contact(
                        name = found.first,
                        number = found.second,
                        photo = found.third,
                        whatsapp = which == 1
                    )
                )
                if (!added) {
                    Toast.makeText(this, "Could not add the contact", Toast.LENGTH_LONG).show()
                }
                renderContacts()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun readContact(uri: Uri): Triple<String, String, String?>? {
        var cursor: Cursor? = null
        return try {
            cursor = contentResolver.query(
                uri,
                arrayOf(
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER,
                    ContactsContract.CommonDataKinds.Phone.PHOTO_URI
                ),
                null,
                null,
                null
            )
            if (cursor == null || !cursor.moveToFirst()) return null
            val name = cursor.getString(0) ?: "Contact"
            val number = cursor.getString(1) ?: return null
            val photo = if (cursor.isNull(2)) null else cursor.getString(2)
            Triple(name, number, photo)
        } catch (e: Exception) {
            null
        } finally {
            try {
                cursor?.close()
            } catch (e: Exception) {
                // Nothing to do.
            }
        }
    }

    private fun renderContacts() {
        if (!::contactsBox.isInitialized) return
        contactsBox.removeAllViews()
        val contacts = QuickCallManager.contacts(this)
        if (contacts.isEmpty()) {
            contactsBox.addView(body("No quick contacts yet."))
            return
        }
        contacts.forEachIndexed { index, contact ->
            val row = cardBox {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(10), dp(12), dp(10))
            }
            row.addView(AvatarView(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(38), dp(38)).apply {
                    rightMargin = dp(12)
                }
                setAvatar(QuickCallManager.avatar(this@MainActivity, contact))
            })

            val texts = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            texts.addView(TextView(this).apply {
                text = contact.name
                setTextColor(fg)
                textSize = 14f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            texts.addView(TextView(this).apply {
                text = if (contact.whatsapp) "WhatsApp call" else "Phone call"
                setTextColor(dim)
                textSize = 11f
            })
            row.addView(texts)

            row.addView(TextView(this).apply {
                text = "✕"
                setTextColor(dim)
                textSize = 15f
                gravity = Gravity.CENTER
                setPadding(dp(12), 0, dp(4), 0)
                isClickable = true
                setOnClickListener {
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle("Remove ${contact.name}?")
                        .setPositiveButton("Remove") { _, _ ->
                            QuickCallManager.remove(this@MainActivity, index)
                            renderContacts()
                        }
                        .setNegativeButton("Keep", null)
                        .show()
                }
            })
            contactsBox.addView(row)
        }
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics)
            .toInt()
}
