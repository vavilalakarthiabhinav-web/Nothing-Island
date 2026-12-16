package com.buffy.dynamicisland

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo

/**
 * Holds the overlay window and wires the modules to the state manager.
 * Ongoing activities are stacked in layers: the first layer is the main
 * pill and the second layer becomes the side bubble.
 */
class IslandService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())

    private lateinit var prefs: IslandPrefs
    private lateinit var controller: IslandViewController
    private lateinit var states: IslandStateManager
    private lateinit var charging: ChargingManager
    private lateinit var bluetooth: BluetoothManager
    private lateinit var glimpses: SystemGlimpseManager

    private var mediaExpanded = false
    private var callExpanded = false
    private var incomingHidden = false
    private var hiddenCallKey: String? = null
    private var swapped = false
    private var callStart = 0L
    private var currentMessage: MessageManager.Message? = null

    private var foregroundPackage: String? = null
    private var landscape = false
    private var ducked = false
    private var locked = false
    private var shadeOpen = false

    private var unread = 0
    private var unreadApp = MessageManager.APP_WHATSAPP
    private var torchOn = false
    private var torchExpanded = false
    private var liveExpanded: String? = null
    private var minimized = false
    private var rotation = 0
    private var restAlerted = false
    private val suppressed = HashSet<String>()
    private lateinit var privacy: PrivacyManager
    private var hotspotExpanded = false
    private var mapExpanded = false
    private var ringerMode = -1

    private var lastLowStep = 0

    private val hideCharging = Runnable { states.clear(KEY_CHARGING) }
    private val hideBluetooth = Runnable { states.clear(KEY_BLUETOOTH) }
    private val hideGlimpse = Runnable { states.clear(KEY_GLIMPSE) }
    private val hideQuick = Runnable { states.clear(KEY_QUICK) }
    private val hideMessage: Runnable = Runnable {
        // A thread the user opened stays open until the user closes it.
        if (states.current(KEY_MESSAGE_EXPAND) != null) {
            handler.postDelayed(hideMessage, 5000L)
            return@Runnable
        }
        controller.closeKeyboard()
        // Slide up first, then shrink away.
        controller.slideMessageUp()
        handler.removeCallbacks(hideMessageNow)
        handler.postDelayed(hideMessageNow, 200L)
    }
    private val hideMessageNow: Runnable = Runnable {
        if (unread > 1) {
            controller.setUnread(unreadApp, unread)
            states.clear(KEY_MESSAGE)
            states.request(KEY_MESSAGE_COUNT, IslandState.MESSAGE_COUNT, IslandViewController.KIND_MESSAGE)
            handler.removeCallbacks(hideUnread)
            handler.postDelayed(hideUnread, 6000L)
        } else {
            currentMessage = null
            states.clear(KEY_MESSAGE)
        }
    }
    private val hideUnread = Runnable {
        unread = 0
        currentMessage = null
        states.clear(KEY_MESSAGE_COUNT)
    }
    private val hideTest = Runnable {
        mediaExpanded = false
        states.clear(KEY_TEST)
        refreshLayers()
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF,
                Intent.ACTION_SCREEN_ON,
                Intent.ACTION_USER_PRESENT -> refreshLayers()
            }
        }
    }

    private val clearSuppressed = Runnable {
        suppressed.clear()
        refreshLayers()
    }

    private val tick = object : Runnable {
        override fun run() {
            if (!::controller.isInitialized) return
            val timerOn = prefs.timerEnabled && TimerManager.isRunning()
            if (timerOn) controller.setTimerText(TimerManager.remainingMillis())
            if (liveTickNeeded()) {
                topLive()?.let { controller.setLive(it.card) }
            }
            if (UtilityManager.timerRunning && UtilityManager.isFinished() && !restAlerted) {
                restAlerted = true
                vibrate()
            }
            if (timerOn || liveTickNeeded()) handler.postDelayed(this, 1000)
        }
    }

    private fun liveTickNeeded(): Boolean =
        ChronoManager.stopwatch != null ||
            ChronoManager.workout != null ||
            ProgressManager.recording != null ||
            UtilityManager.timerRunning

    private fun vibrate() {
        try {
            val manager = getSystemService(VIBRATOR_SERVICE) as android.os.Vibrator
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                manager.vibrate(android.os.VibrationEffect.createWaveform(
                    longArrayOf(0L, 120L, 90L, 180L), -1
                ))
            } else {
                @Suppress("DEPRECATION")
                manager.vibrate(longArrayOf(0L, 120L, 90L, 180L), -1)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Vibrate failed: ${e.message}")
        }
    }

    private val poll = object : Runnable {
        override fun run() {
            if (MediaManager.title.isEmpty()) MediaManager.refresh(this@IslandService)
            MediaManager.expireIfIdle()
            if (mediaExpanded && !mediaActive()) {
                mediaExpanded = false
                refreshLayers()
            }
            CallManager.poll(this@IslandService)
            handler.postDelayed(this, 5000)
        }
    }

    private val callTick = object : Runnable {
        override fun run() {
            if (CallManager.current != null && callStart > 0L) {
                val seconds = (System.currentTimeMillis() - callStart) / 1000
                controller.setCallDuration(seconds)
                handler.postDelayed(this, 1000)
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        try {
            prefs = IslandPrefs(this)
            landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
            states = IslandStateManager { state, kind -> onMain { controller.render(state, kind) } }
            controller = IslandViewController(this, prefs, actions)
            controller.show()

            MediaManager.setListener {
                onMain {
                    controller.setMedia(
                        MediaManager.title,
                        MediaManager.artist,
                        MediaManager.art,
                        MediaManager.playing
                    )
                    refreshLayers()
                }
            }
            MessageManager.setListener(object : MessageManager.Listener {
                override fun onMessage(message: MessageManager.Message) {
                    onMain { showMessage(message) }
                }
            })
            CallManager.setListener(object : CallManager.Listener {
                override fun onIncoming(call: CallManager.Call) {
                    onMain {
                        val sameHidden = incomingHidden && call.key != null &&
                            call.key == hiddenCallKey
                        if (!sameHidden) {
                            minimized = false
                            incomingHidden = false
                            hiddenCallKey = null
                            callExpanded = false
                        }
                        callStart = call.startMillis
                        controller.setCall(call.caller, call.source, call.avatar, true)
                        controller.setCallControls(CallManager.muted, CallManager.speaker)
                        refreshLayers()
                    }
                }

                override fun onOngoing(call: CallManager.Call) {
                    onMain {
                        callStart = call.startMillis
                        controller.setCall(call.caller, call.source, call.avatar, false)
                        controller.setCallControls(CallManager.muted, CallManager.speaker)
                        refreshLayers()
                        handler.removeCallbacks(callTick)
                        handler.post(callTick)
                    }
                }

                override fun onEnded() {
                    onMain {
                        handler.removeCallbacks(callTick)
                        val wasHidden = hiddenCallKey != null
                        incomingHidden = false
                        hiddenCallKey = null
                        if (wasHidden) minimized = false
                        callExpanded = false
                        callStart = 0L
                        refreshLayers()
                    }
                }
            })
            TimerManager.onChange = { onMain { refreshLayers() } }
            ChronoManager.onChange = { onMain { refreshLayers() } }
            ShazamManager.onChange = {
                val match = ShazamManager.current
                if (match != null && !match.listening) liveExpanded = KIND_SHAZAM
                onMain { refreshLayers() }
            }
            LiveActivityParser.onChange = { onMain { refreshLayers() } }
            ProgressManager.onChange = { onMain { refreshLayers() } }
            UtilityManager.onChange = { onMain { minimized = false; refreshLayers() } }
            TorchManager.prepare(this)
            privacy = PrivacyManager(this) { camera, mic ->
                onMain {
                    if (::controller.isInitialized) {
                        controller.setPrivacy(camera && prefs.privacyEnabled, mic && prefs.privacyEnabled)
                    }
                }
            }
            privacy.start()

            charging = ChargingManager(
                context = this,
                onPluggedIn = { percent ->
                    if (prefs.chargingEnabled) showCharging(percent, 3500L)
                },
                onLevelChanged = { percent, plugged ->
                    if (!plugged) checkLowBattery(percent)
                }
            )
            charging.start()

            bluetooth = BluetoothManager(
                context = this,
                onConnected = { name, level ->
                    if (prefs.bluetoothEnabled) showBluetooth(name, level, 4000L)
                },
                onBatteryChanged = { name, level ->
                    if (states.current(KEY_BLUETOOTH) != null) controller.setBluetooth(name, level)
                }
            )
            bluetooth.start()

            glimpses = SystemGlimpseManager(this, object : SystemGlimpseManager.Listener {
                override fun onRingerChanged(mode: Int) = onMain {
                    ringerMode = mode
                    refreshLayers()
                }

                override fun onDoNotDisturb(on: Boolean) = onMain {
                    if (!prefs.glimpsesEnabled) return@onMain
                    showGlimpse("🌙", if (on) "Do Not Disturb on" else "Do Not Disturb off", "Focus", null, 2000L)
                }

                override fun onTorchChanged(enabled: Boolean, cameraId: String?) = onMain {
                    torchOn = enabled
                    if (!enabled) torchExpanded = false
                    refreshLayers()
                }
            })
            glimpses.start()
            ringerMode = try {
                (getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager).ringerMode
            } catch (e: Exception) {
                -1
            }

            HotspotManager.start(this) { on ->
                onMain {
                    controller.setHotspot(on)
                    if (!on) hotspotExpanded = false
                    refreshLayers()
                }
            }
            MapsManager.setListener {
                onMain {
                    val nav = MapsManager.current
                    if (nav == null) {
                        mapExpanded = false
                        states.clear(KEY_MAP)
                    } else {
                        controller.setMap(nav.distance, nav.street, nav.eta)
                        refreshLayers()
                    }
                }
            }
            try {
                val filter = IntentFilter().apply {
                    addAction(Intent.ACTION_SCREEN_OFF)
                    addAction(Intent.ACTION_SCREEN_ON)
                    addAction(Intent.ACTION_USER_PRESENT)
                }
                registerReceiver(screenReceiver, filter)
            } catch (e: Exception) {
                Log.w(TAG, "Screen receiver failed: ${e.message}")
            }

            MediaManager.refresh(this, force = true)
            CallManager.poll(this)
            handler.postDelayed(poll, 5000)
            handler.post(tick)
            applySmartHide()
        } catch (e: Exception) {
            Log.e(TAG, "Start failed: ${e.message}", e)
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val e = event ?: return
        when (e.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                trackShade(e)
                val pkg = e.packageName?.toString() ?: return
                if (pkg != SYSTEM_UI && pkg != foregroundPackage) {
                    foregroundPackage = pkg
                    applySmartHide()
                }
            }
            AccessibilityEvent.TYPE_WINDOWS_CHANGED -> trackShade(e)
        }
    }

    /** The island steps aside while the shade or Quick Settings is open. */
    private fun trackShade(e: AccessibilityEvent) {
        val cls = e.className?.toString().orEmpty()
        val pkg = e.packageName?.toString().orEmpty()
        val marked = pkg == SYSTEM_UI &&
            SHADE_CLASSES.any { cls.contains(it, ignoreCase = true) }
        val open = if (marked) true else shadeWindowOnScreen()
        if (open == shadeOpen) return
        shadeOpen = open
        onMain {
            if (::controller.isInitialized) controller.setShadeOpen(open)
        }
    }

    /** Fallback check: is a SystemUI shade window on screen right now? */
    private fun shadeWindowOnScreen(): Boolean = try {
        windows.any { window ->
            val title = window.title?.toString().orEmpty()
            window.type == AccessibilityWindowInfo.TYPE_SYSTEM &&
                SHADE_CLASSES.any { title.contains(it, ignoreCase = true) }
        }
    } catch (e: Exception) {
        false
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        landscape = newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE
        if (::controller.isInitialized) controller.onScreenChanged()
        applySmartHide()
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        release()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        release()
        super.onDestroy()
    }

    private fun release() {
        handler.removeCallbacksAndMessages(null)
        try {
            charging.stop()
        } catch (e: Exception) {
            Log.w(TAG, "Charging stop failed: ${e.message}")
        }
        try {
            bluetooth.stop()
        } catch (e: Exception) {
            Log.w(TAG, "Bluetooth stop failed: ${e.message}")
        }
        try {
            glimpses.stop()
        } catch (e: Exception) {
            Log.w(TAG, "Glimpse stop failed: ${e.message}")
        }
        HotspotManager.stop()
        MapsManager.setListener(null)
        try {
            if (::privacy.isInitialized) privacy.stop()
        } catch (e: Exception) {
            Log.w(TAG, "Privacy stop failed: ${e.message}")
        }
        ChronoManager.onChange = null
        ShazamManager.onChange = null
        LiveActivityParser.onChange = null
        ProgressManager.onChange = null
        UtilityManager.onChange = null
        try {
            unregisterReceiver(screenReceiver)
        } catch (e: Exception) {
            Log.w(TAG, "Screen receiver stop failed: ${e.message}")
        }
        if (::controller.isInitialized) controller.hide()
        MediaManager.setListener(null)
        MessageManager.setListener(null)
        CallManager.setListener(null)
        TimerManager.onChange = null
        if (instance === this) instance = null
    }

    private fun onMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else handler.post(block)
    }

    // ------------------------------------------------------------- layers

    private fun mediaActive(): Boolean {
        if (!prefs.mediaEnabled) return false
        if (MediaManager.title.isEmpty() && MediaManager.art == null) return false
        return MediaManager.active()
    }

    /** The lock screen must never stretch: only a ringing call may show. */
    private fun keyguardLocked(): Boolean = try {
        (getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager).isKeyguardLocked
    } catch (e: Exception) {
        false
    }

    private fun ongoingCall(): CallManager.Call? =
        CallManager.current?.takeIf { it.phase == CallManager.Phase.ONGOING }

    private fun refreshLayers() {
        if (!::controller.isInitialized || !::prefs.isInitialized) return

        val incoming = CallManager.current?.takeIf { it.phase == CallManager.Phase.INCOMING }
        if (incoming != null && !incomingHidden) {
            controller.setSecondary(null)
            states.request(KEY_PRIMARY, IslandState.CALL_INCOMING, IslandViewController.KIND_CALL)
            return
        }

        // Lock screen, or screen off: keep Standby Mode. No random stretch.
        locked = keyguardLocked()
        if (locked) {
            mediaExpanded = false
            states.clear(KEY_PRIMARY)
            states.clear(KEY_MESSAGE)
            states.clear(KEY_MESSAGE_COUNT)
            states.clear(KEY_HOTSPOT)
            states.clear(KEY_TORCH)
            states.clear(KEY_MAP)
            clearLiveKeys()
            states.clear(KEY_MIN)
            controller.setSecondary(null)
            return
        }

        // A sideways swipe can park every activity in Standby for a while.
        if (minimized) {
            mediaExpanded = false
            states.clear(KEY_PRIMARY)
            states.clear(KEY_MESSAGE)
            states.clear(KEY_MESSAGE_COUNT)
            states.clear(KEY_HOTSPOT)
            states.clear(KEY_TORCH)
            states.clear(KEY_MAP)
            clearLiveKeys()
            controller.setSecondary(null)
            states.request(KEY_MIN, IslandState.STANDBY, KIND_MIN)
            return
        }
        states.clear(KEY_MIN)

        // New iPhone-style live activities. The highest one draws the card.
        val modules = liveModules()
        for (module in modules) states.request(module.key, module.state, module.kind)
        for (key in LIVE_KEYS) {
            if (modules.none { it.key == key }) states.clear(key)
        }
        modules.maxByOrNull { it.state.priority }?.let { controller.setLive(it.card) }

        // Small single-purpose layers. The highest priority wins.
        // The silent/vibrate pill is removed. It covered the island too often.
        states.clear(KEY_RINGER)
        if (HotspotManager.active) {
            states.request(
                KEY_HOTSPOT,
                if (hotspotExpanded) IslandState.HOTSPOT_EXPANDED else IslandState.HOTSPOT,
                IslandViewController.KIND_HOTSPOT
            )
        } else {
            hotspotExpanded = false
            states.clear(KEY_HOTSPOT)
        }
        if (torchOn) {
            states.request(
                KEY_TORCH,
                if (torchExpanded) IslandState.TORCH_EXPANDED else IslandState.TORCH,
                IslandViewController.KIND_TORCH
            )
        } else {
            torchExpanded = false
            states.clear(KEY_TORCH)
        }
        val nav = MapsManager.current
        if (nav != null) {
            controller.setMap(nav.distance, nav.street, nav.eta)
            controller.setMapActions(nav.actions.map { it.first })
            states.request(
                KEY_MAP,
                if (mapExpanded) IslandState.MAP_EXPANDED else IslandState.MAP,
                IslandViewController.KIND_MAP
            )
        } else {
            mapExpanded = false
            states.clear(KEY_MAP)
        }

        val layers = ArrayList<String>()
        val call = ongoingCall()
        if (call != null) layers.add(IslandViewController.KIND_CALL)
        if (prefs.timerEnabled && TimerManager.isRunning()) layers.add(IslandViewController.KIND_TIMER)
        if (mediaActive()) layers.add(IslandViewController.KIND_MEDIA)

        if (layers.isEmpty()) {
            states.clear(KEY_PRIMARY)
            controller.setSecondary(null)
            return
        }

        val order = if (rotation != 0 && layers.size > 1) {
            val shift = ((rotation % layers.size) + layers.size) % layers.size
            layers.drop(shift) + layers.take(shift)
        } else {
            layers
        }

        when (order[0]) {
            IslandViewController.KIND_CALL -> states.request(
                KEY_PRIMARY,
                if (callExpanded) IslandState.CALL_ONGOING_EXPANDED else IslandState.CALL_ONGOING,
                IslandViewController.KIND_CALL
            )
            IslandViewController.KIND_TIMER -> {
                controller.setTimerText(TimerManager.remainingMillis())
                states.request(KEY_PRIMARY, IslandState.TIMER, IslandViewController.KIND_TIMER)
                handler.removeCallbacks(tick)
                handler.post(tick)
            }
            else -> states.request(
                KEY_PRIMARY,
                if (mediaExpanded) IslandState.EXPANDED else IslandState.COMPACT,
                IslandViewController.KIND_MEDIA
            )
        }

        val second = order.getOrNull(1)
        val secondary = when (second) {
            IslandViewController.KIND_MEDIA ->
                BubbleData(IslandViewController.KIND_MEDIA, MediaManager.art, "♪")
            IslandViewController.KIND_TIMER ->
                BubbleData(IslandViewController.KIND_TIMER, null, "⏱")
            IslandViewController.KIND_CALL ->
                BubbleData(IslandViewController.KIND_CALL, call?.avatar, "☎")
            else -> null
        }
        // Hotspot never wins the main pill. When something else is active,
        // it moves to the small detached side bubble instead.
        controller.setSecondary(
            secondary ?: if (HotspotManager.active) {
                BubbleData(
                    IslandViewController.KIND_HOTSPOT,
                    null,
                    "",
                    R.drawable.ic_ios_link
                )
            } else {
                null
            }
        )
    }

    // ------------------------------------------------------ live activities

    private class LiveModule(
        val key: String,
        val kind: String,
        val state: IslandState,
        val card: LiveCard
    )

    /** Every active live module, in no special order. The state decides. */
    private fun liveModules(): List<LiveModule> {
        val list = ArrayList<LiveModule>()

        val alarm = ChronoManager.alarm
        if (prefs.alarmsEnabled && alarm != null) {
            list.add(
                LiveModule(
                    KEY_ALARM, KIND_ALARM, IslandState.ALARM_EXPANDED,
                    LiveCard(
                        iconRes = R.drawable.ic_alarm, accent = AMBER, label = "ALARM",
                        title = alarm.title.ifBlank { "Alarm" },
                        subtitle = alarm.detail.ifBlank { "Snooze or dismiss" },
                        value = "",
                        actions = listOf(
                            LiveAction("Snooze", AMBER),
                            LiveAction("Dismiss", RED, true)
                        )
                    )
                )
            )
        }

        val recording = ProgressManager.recording
        if (prefs.screenRecordingEnabled && recording != null) {
            list.add(
                LiveModule(
                    KEY_SCREENREC, KIND_SCREENREC,
                    if (liveExpanded == KIND_SCREENREC) IslandState.SCREENREC_EXPANDED
                    else IslandState.SCREENREC,
                    LiveCard(
                        iconRes = R.drawable.ic_record, accent = RED, label = "RECORDING",
                        title = "Recording your screen",
                        subtitle = "Tap Stop when you finish",
                        value = clockText(ProgressManager.recordingMillis() / 1000),
                        actions = listOf(LiveAction("Stop", RED, true))
                    )
                )
            )
        }

        val utility = utilsCard()
        if (utility != null) {
            list.add(
                LiveModule(
                    KEY_UTIL, KIND_UTIL,
                    if (liveExpanded == KIND_UTIL) IslandState.STOPWATCH_EXPANDED
                    else IslandState.STOPWATCH,
                    utility
                )
            )
        }

        val stopwatch = ChronoManager.stopwatch
        if (prefs.stopwatchEnabled && stopwatch != null) {
            val text = clockText(ChronoManager.stopwatchMillis() / 1000)
            list.add(
                LiveModule(
                    KEY_STOPWATCH, KIND_STOPWATCH,
                    if (liveExpanded == KIND_STOPWATCH) IslandState.STOPWATCH_EXPANDED
                    else IslandState.STOPWATCH,
                    LiveCard(
                        iconRes = R.drawable.ic_stopwatch, accent = AMBER, label = "STOPWATCH",
                        title = text, subtitle = "Pause, lap or reset on expand",
                        value = text,
                        actions = listOf(
                            LiveAction("Pause", AMBER),
                            LiveAction("Lap", WHITE),
                            LiveAction("Reset", RED)
                        )
                    )
                )
            )
        }

        val ride = LiveActivityParser.ride
        if (prefs.ridesEnabled && ride != null) {
            list.add(
                LiveModule(
                    KEY_RIDE, KIND_RIDE,
                    if (liveExpanded == KIND_RIDE) IslandState.RIDE_EXPANDED
                    else IslandState.RIDE,
                    LiveCard(
                        iconRes = R.drawable.ic_ride, icon = ride.icon, accent = WHITE,
                        label = ride.provider.uppercase(),
                        title = ride.status,
                        subtitle = ride.detail.ifBlank { "Live activity" },
                        value = ride.badge, progress = ride.progress,
                        actions = listOf(LiveAction("Open", WHITE))
                    )
                )
            )
        }

        val match = ShazamManager.current
        if (prefs.shazamEnabled && match != null) {
            list.add(
                LiveModule(
                    KEY_SHAZAM, KIND_SHAZAM,
                    if (liveExpanded == KIND_SHAZAM) IslandState.SHAZAM_EXPANDED
                    else IslandState.SHAZAM,
                    LiveCard(
                        iconRes = R.drawable.ic_shazam, icon = match.icon, accent = CYAN,
                        label = "SHAZAM",
                        title = if (match.listening) "Listening..." else match.title,
                        subtitle = match.artist,
                        value = if (match.listening) "" else "♪",
                        progress = if (match.listening) -1f else -2f,
                        actions = if (match.listening) emptyList()
                        else listOf(LiveAction("Open", CYAN, true))
                    )
                )
            )
        }

        val workout = ChronoManager.workout
        if (prefs.workoutsEnabled && workout != null) {
            list.add(
                LiveModule(
                    KEY_WORKOUT, KIND_WORKOUT,
                    if (liveExpanded == KIND_WORKOUT) IslandState.WORKOUT_EXPANDED
                    else IslandState.WORKOUT,
                    LiveCard(
                        iconRes = R.drawable.ic_runner, accent = GREEN, label = "WORKOUT",
                        title = workout.title, subtitle = workout.detail, value = "",
                        actions = listOf(LiveAction("Open", GREEN))
                    )
                )
            )
        }

        val score = LiveActivityParser.score
        if (prefs.sportsEnabled && score != null) {
            list.add(
                LiveModule(
                    KEY_SCORE, KIND_SCORE,
                    if (liveExpanded == KIND_SCORE) IslandState.SCORE_EXPANDED
                    else IslandState.SCORE,
                    LiveCard(
                        iconRes = R.drawable.ic_score, icon = score.icon, accent = CYAN,
                        label = score.provider.uppercase(), title = score.status,
                        subtitle = score.detail, value = score.badge,
                        actions = listOf(LiveAction("Open", CYAN))
                    )
                )
            )
        }

        val transfer = ProgressManager.transfer
        if (prefs.filesEnabled && transfer != null) {
            list.add(
                LiveModule(
                    KEY_FILE, KIND_FILE,
                    if (liveExpanded == KIND_FILE) IslandState.FILE_EXPANDED
                    else IslandState.FILE,
                    LiveCard(
                        iconRes = R.drawable.ic_share, icon = transfer.icon, accent = BLUE,
                        label = "TRANSFER", title = transfer.title,
                        subtitle = transfer.detail.ifBlank { "In progress" },
                        value = "${(transfer.progress * 100).toInt()}%",
                        progress = transfer.progress,
                        actions = listOf(LiveAction("Cancel", RED))
                    )
                )
            )
        }

        val pinned = UtilityManager.kind == UtilityManager.KIND_PINNED
        if (prefs.pinnedEnabled && pinned) {
            list.add(
                LiveModule(
                    KEY_PINNED, KIND_PINNED,
                    if (liveExpanded == KIND_PINNED) IslandState.PINNED_EXPANDED
                    else IslandState.PINNED,
                    LiveCard(
                        iconRes = R.drawable.ic_pin, accent = WHITE, label = "PINNED NOTE",
                        title = UtilityManager.note.ifBlank { "Empty note" },
                        subtitle = "Unpin when you are done", value = "",
                        actions = listOf(LiveAction("Unpin", WHITE))
                    )
                )
            )
        }

        list.removeAll { it.kind in suppressed }
        return list
    }

    private fun utilsCard(): LiveCard? {
        if (!UtilityManager.active) return null
        val remaining = clockText(UtilityManager.remainingMillis() / 1000)
        return when (UtilityManager.kind) {
            UtilityManager.KIND_REST -> LiveCard(
                iconRes = R.drawable.ic_rest, accent = CYAN, label = "GYM REST",
                title = UtilityManager.label.ifBlank { "Rest" },
                subtitle = if (UtilityManager.isPaused()) "Paused" else "Rest and breathe",
                value = remaining,
                actions = listOf(LiveAction("+15s", CYAN), LiveAction("Reset", WHITE))
            )
            UtilityManager.KIND_PARKING -> LiveCard(
                iconRes = R.drawable.ic_parking, accent = GREEN, label = "PARKING",
                title = "Parking timer",
                subtitle = UtilityManager.note.ifBlank { "Spot saved" },
                value = remaining,
                actions = listOf(LiveAction("+15 min", GREEN), LiveAction("End", RED))
            )
            else -> null
        }
    }

    private fun topLive(): LiveModule? = liveModules().maxByOrNull { it.state.priority }

    private fun clearLiveKeys() {
        for (key in LIVE_KEYS) states.clear(key)
    }

    private fun activeLayers(): List<String> {
        val list = ArrayList<String>()
        if (CallManager.current?.phase == CallManager.Phase.ONGOING) {
            list.add(IslandViewController.KIND_CALL)
        }
        if (prefs.timerEnabled && TimerManager.isRunning()) {
            list.add(IslandViewController.KIND_TIMER)
        }
        if (mediaActive()) list.add(IslandViewController.KIND_MEDIA)
        return list
    }

    private fun clockText(seconds: Long): String {
        val safe = seconds.coerceAtLeast(0L)
        val hours = safe / 3600
        val minutes = (safe % 3600) / 60
        val rest = safe % 60
        return if (hours > 0) String.format("%d:%02d:%02d", hours, minutes, rest)
        else String.format("%d:%02d", minutes, rest)
    }

    // --------------------------------------------------------- pop-ins

    private fun showCharging(percent: Int, holdMs: Long) {
        onMain {
            if (keyguardLocked()) return@onMain
            minimized = false
            controller.setCharging(percent)
            states.request(KEY_CHARGING, IslandState.POPIN, IslandViewController.KIND_CHARGING)
            handler.removeCallbacks(hideCharging)
            handler.postDelayed(hideCharging, holdMs)
        }
    }

    private fun showBluetooth(name: String, level: Int, holdMs: Long) {
        onMain {
            if (keyguardLocked()) return@onMain
            minimized = false
            controller.setBluetooth(name, level)
            states.request(KEY_BLUETOOTH, IslandState.POPIN, IslandViewController.KIND_BLUETOOTH)
            handler.removeCallbacks(hideBluetooth)
            handler.postDelayed(hideBluetooth, holdMs)
        }
    }

    private fun showGlimpse(
        icon: String,
        title: String,
        subtitle: String,
        action: String?,
        holdMs: Long
    ) {
        if (keyguardLocked()) return
        minimized = false
        controller.setGlimpse(icon, title, subtitle, action)
        states.request(KEY_GLIMPSE, IslandState.POPIN, IslandViewController.KIND_GLIMPSE)
        handler.removeCallbacks(hideGlimpse)
        handler.postDelayed(hideGlimpse, holdMs)
    }

    private fun checkLowBattery(percent: Int) {
        if (!prefs.glimpsesEnabled) return
        if (percent > 21) {
            lastLowStep = 0
            return
        }
        if (percent <= 15 && lastLowStep < 15) {
            lastLowStep = 15
            showGlimpse("🪫", "Low battery", "$percent% left", null, 2200L)
        } else if (percent <= 20 && lastLowStep < 20) {
            lastLowStep = 20
            showGlimpse("🪫", "Battery at $percent%", "Charge soon", null, 2200L)
        }
    }

    // --------------------------------------------------------- messages

    private fun showMessage(message: MessageManager.Message) {
        if (keyguardLocked()) return
        minimized = false
        val open = states.current(KEY_MESSAGE) != null ||
            states.current(KEY_MESSAGE_COUNT) != null ||
            states.current(KEY_MESSAGE_EXPAND) != null
        val sameChat = currentMessage?.let {
            it.app == message.app && it.sender == message.sender
        } == true
        unread = if (open) unread + 1 else 1
        unreadApp = message.app
        currentMessage = message
        states.clear(KEY_MESSAGE_COUNT)
        controller.setMessage(
            message.app,
            message.sender,
            message.lines,
            message.avatar,
            message.remoteInputs.isNotEmpty(),
            unread
        )
        handler.removeCallbacks(hideMessage)
        handler.removeCallbacks(hideMessageNow)
        handler.removeCallbacks(hideUnread)
        handler.postDelayed(hideMessage, 3600L)
        if (open && sameChat) {
            // The same chat is already open: only the text changes.
            return
        }
        states.request(KEY_MESSAGE, IslandState.MESSAGE, IslandViewController.KIND_MESSAGE)
    }

    private fun dismissMessage() {
        handler.removeCallbacks(hideMessage)
        handler.removeCallbacks(hideMessageNow)
        handler.removeCallbacks(hideUnread)
        controller.closeKeyboard()
        currentMessage = null
        unread = 0
        states.clear(KEY_MESSAGE)
        states.clear(KEY_MESSAGE_COUNT)
        states.clear(KEY_MESSAGE_EXPAND)
    }

    // ------------------------------------------------------- quick calls

    private fun showQuickCalls() {
        if (!prefs.quickCallsEnabled) return
        val contacts = QuickCallManager.contacts(this)
        if (contacts.isEmpty()) {
            openSetup()
            return
        }
        val chips = contacts.take(4).map {
            QuickContact(it.name.ifBlank { it.number }, QuickCallManager.avatar(this, it))
        }
        controller.setQuickContacts(chips)
        states.request(KEY_QUICK, IslandState.QUICK_CALL, IslandViewController.KIND_QUICK)
        handler.removeCallbacks(hideQuick)
        handler.postDelayed(hideQuick, 8000L)
    }

    private fun openSetup() {
        try {
            startActivity(
                Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (e: Exception) {
            Log.w(TAG, "Open setup failed: ${e.message}")
        }
    }

    // -------------------------------------------------------- smart hide

    private fun applySmartHide() {
        if (!::prefs.isInitialized || !::controller.isInitialized) return
        val ringing = CallManager.current?.phase == CallManager.Phase.INCOMING
        val hide = prefs.smartHideEnabled && landscape && !ringing &&
            foregroundPackage != null && isVideoApp(foregroundPackage!!)
        if (hide == ducked) return
        ducked = hide
        controller.setDucked(hide)
    }

    private fun isVideoApp(pkg: String): Boolean {
        if (pkg in VIDEO_PACKAGES) return true
        if (pkg.contains("netflix") || pkg.contains("primevideo") || pkg.contains("hotstar")) return true
        // Most games hide the status bar in landscape too.
        return pkg.contains("game") || pkg.contains("games")
    }

    // ------------------------------------------------------------- actions

    private val actions = object : IslandViewController.Callback {
        override fun onExpand() {
            if (!mediaActive()) return
            mediaExpanded = true
            refreshLayers()
        }

        override fun onCollapse() {
            mediaExpanded = false
            callExpanded = false
            torchExpanded = false
            hotspotExpanded = false
            mapExpanded = false
            liveExpanded = null
            minimized = false
            suppressed.clear()
            states.clear(KEY_TEST)
            states.clear(KEY_QUICK)
            refreshLayers()
        }

        override fun onLongPress() {
            if (mediaActive()) {
                MediaManager.openApp(this@IslandService)
            } else {
                showQuickCalls()
            }
        }

        override fun onQuickCallBar() {
            handler.removeCallbacks(hideQuick)
            if (states.current(KEY_QUICK) == null) {
                showQuickCalls()
            } else {
                states.clear(KEY_QUICK)
            }
        }

        override fun onPrevious() = MediaManager.previous()

        override fun onPlayPause() = MediaManager.playPause()

        override fun onNext() = MediaManager.next()

        override fun onSeekTo(positionMs: Long) = MediaManager.seekTo(positionMs)

        override fun onToggleFavorite() {
            if (MediaManager.toggleFavorite()) {
                controller.setFavorite(MediaManager.favorite)
            } else {
                MediaManager.openApp(this@IslandService)
            }
        }

        override fun onAudioOutput() = MediaManager.showOutputPanel(this@IslandService)

        override fun onMessageTap() {
            val message = currentMessage ?: return
            handler.removeCallbacks(hideMessage)
            val count = unread
            unread = 0
            controller.setMessage(
                message.app,
                message.sender,
                message.lines,
                message.avatar,
                message.remoteInputs.isNotEmpty(),
                count
            )
            states.clear(KEY_MESSAGE_COUNT)
            states.request(KEY_MESSAGE_EXPAND, IslandState.MESSAGE_EXPANDED, IslandViewController.KIND_MESSAGE)
        }

        override fun onMessageCollapse() = dismissMessage()

        override fun onHotspotTap() {
            hotspotExpanded = true
            refreshLayers()
        }

        override fun onHotspotSettings() {
            try {
                startActivity(
                    Intent(Settings.ACTION_WIRELESS_SETTINGS)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } catch (e: Exception) {
                Log.w(TAG, "Hotspot settings failed: ${e.message}")
            }
        }

        override fun onTorchTap() {
            torchExpanded = true
            refreshLayers()
        }

        override fun onTorchOff() {
            glimpses.turnTorchOff()
            torchExpanded = false
            torchOn = false
            refreshLayers()
        }

        override fun onRingerToggle() {
            val next = if (ringerMode == 0) 2 else 0
            glimpses.setRinger(next)
        }

        override fun onMapTap() {
            if (!mapExpanded) {
                mapExpanded = true
                refreshLayers()
            } else {
                MapsManager.open(this@IslandService)
            }
        }

        override fun onMessageDismiss() = dismissMessage()

        override fun onReply(text: String) {
            currentMessage?.let { MessageManager.reply(this@IslandService, it, text) }
            dismissMessage()
        }

        override fun onOpenChat() {
            currentMessage?.let { MessageManager.openChat(this@IslandService, it) }
            dismissMessage()
        }

        override fun onAcceptCall() {
            if (!CallManager.accept(this@IslandService)) {
                toast("Allow phone access to answer calls")
            }
        }

        override fun onDeclineCall() {
            CallManager.decline(this@IslandService)
        }

        override fun onHangUp() {
            CallManager.hangUp(this@IslandService)
        }

        override fun onToggleMute() {
            val muted = CallManager.toggleMute(this@IslandService)
            controller.setCallControls(muted, CallManager.speaker)
        }

        override fun onToggleSpeaker() {
            val speaker = CallManager.toggleSpeaker(this@IslandService)
            controller.setCallControls(CallManager.muted, speaker)
        }

        override fun onCallExpand() {
            if (CallManager.current == null) return
            callExpanded = true
            refreshLayers()
        }

        override fun onCallCollapse() {
            if (CallManager.current?.phase == CallManager.Phase.INCOMING) {
                minimizeIncomingCall()
                return
            }
            callExpanded = false
            refreshLayers()
        }

        override fun onQuickContact(index: Int) {
            val contact = QuickCallManager.contacts(this@IslandService).getOrNull(index) ?: return
            QuickCallManager.call(this@IslandService, contact)
            handler.removeCallbacks(hideQuick)
            states.clear(KEY_QUICK)
        }

        override fun onAddQuickContact() {
            handler.removeCallbacks(hideQuick)
            states.clear(KEY_QUICK)
            openSetup()
        }

        override fun onTimerTap() {
            states.request(KEY_PRIMARY, IslandState.TIMER_EXPANDED, IslandViewController.KIND_TIMER)
        }

        override fun onTimerPause() {
            if (TimerManager.isPaused()) TimerManager.resume(this@IslandService)
            else TimerManager.pause(this@IslandService)
        }

        override fun onTimerResume() = TimerManager.resume(this@IslandService)

        override fun onTimerCancel() {
            TimerManager.cancel(this@IslandService)
            refreshLayers()
        }

        override fun onSwapLayers() {
            swapped = !swapped
            rotation += 1
            refreshLayers()
        }

        override fun onSwipe(direction: Int) {
            if (CallManager.current?.phase == CallManager.Phase.INCOMING) {
                minimizeIncomingCall()
                return
            }
            val modules = liveModules()
            if (modules.size > 1) {
                // Cycle the live cards: the top one steps back for a while.
                suppressed.add(modules.maxByOrNull { it.state.priority }?.kind ?: "")
                handler.removeCallbacks(clearSuppressed)
                handler.postDelayed(clearSuppressed, 12000L)
                refreshLayers()
                return
            }
            if (modules.size == 1 && activeLayers().isEmpty()) {
                minimized = true
                liveExpanded = null
                refreshLayers()
                return
            }
            val count = activeLayers().size
            if (count > 1) {
                rotation += if (direction > 0) 1 else -1
                refreshLayers()
            } else if (count == 1) {
                minimized = true
                liveExpanded = null
                refreshLayers()
            }
        }

        override fun onStandbyRestore() {
            minimized = false
            incomingHidden = false
            hiddenCallKey = null
            rotation = 0
            suppressed.clear()
            refreshLayers()
        }

        override fun onLiveTap() {
            val top = topLive() ?: return
            liveExpanded = top.kind
            refreshLayers()
        }

        override fun onLiveCollapse() {
            liveExpanded = null
            refreshLayers()
        }

        override fun onLiveAction(index: Int) {
            when (liveExpanded ?: "") {
                KIND_ALARM -> if (index == 0) ChronoManager.sendSnooze()
                else ChronoManager.sendDismiss()
                KIND_STOPWATCH -> when (index) {
                    0 -> ChronoManager.pauseStopwatch()
                    1 -> ChronoManager.lapStopwatch()
                    else -> ChronoManager.resetStopwatch()
                }
                KIND_UTIL -> when (UtilityManager.kind) {
                    UtilityManager.KIND_REST -> if (index == 0) {
                        UtilityManager.addTime(15)
                        restAlerted = false
                    } else UtilityManager.clear()
                    else -> if (index == 0) UtilityManager.addTime(15 * 60)
                    else UtilityManager.clear()
                }
                KIND_PINNED -> UtilityManager.unpin()
                KIND_FILE -> ProgressManager.cancelTransfer()
                KIND_SCREENREC -> ProgressManager.stopRecording()
                KIND_RIDE -> LiveActivityParser.ride?.let {
                    LiveActivityParser.open(this@IslandService, it.pkg)
                }
                KIND_SCORE -> LiveActivityParser.score?.let {
                    LiveActivityParser.open(this@IslandService, it.pkg)
                }
                KIND_WORKOUT -> ChronoManager.workout?.let {
                    LiveActivityParser.open(this@IslandService, it.pkg)
                }
                KIND_SHAZAM -> ShazamManager.open(this@IslandService)
            }
            if (liveExpanded == KIND_ALARM || liveExpanded == KIND_FILE ||
                liveExpanded == KIND_SCREENREC
            ) {
                liveExpanded = null
            }
            refreshLayers()
        }

        override fun onTorchLevel(level: Int) {
            TorchManager.setLevel(this@IslandService, level)
        }

        override fun onMapAction(index: Int) {
            MapsManager.sendAction(index)
        }

        override fun onCallAudioOutput() {
            MediaManager.showOutputPanel(this@IslandService)
        }

        override fun onOpenApp() {
            if (mediaActive()) MediaManager.openApp(this@IslandService)
            else onExpand()
        }

        override fun onGlimpseAction() {
            glimpses.turnTorchOff()
            handler.removeCallbacks(hideGlimpse)
            states.clear(KEY_GLIMPSE)
        }
    }

    /** Parks a ringing call in Standby so the user can ignore it. */
    private fun minimizeIncomingCall() {
        val call = CallManager.current ?: return
        if (call.phase != CallManager.Phase.INCOMING) return
        incomingHidden = true
        hiddenCallKey = call.key
        minimized = true
        callExpanded = false
        refreshLayers()
    }

    // --------------------------------------------------------- test buttons

    fun testCharging() {
        showCharging(currentBattery(), 3500L)
    }

    fun testBluetooth() {
        showBluetooth("Nothing Ear (a)", 76, 4000L)
    }

    fun testExpand() {
        onMain {
            if (!::controller.isInitialized) return@onMain
            controller.setMedia("Midnight City", "M83", null, true)
            mediaExpanded = true
            states.clear(KEY_PRIMARY)
            states.request(KEY_TEST, IslandState.EXPANDED, IslandViewController.KIND_MEDIA)
            handler.removeCallbacks(hideTest)
            handler.postDelayed(hideTest, 8000L)
        }
    }

    fun testMessage() {
        onMain {
            currentMessage = null
            unread = 1
            unreadApp = MessageManager.APP_WHATSAPP
            controller.setMessage(
                MessageManager.APP_WHATSAPP,
                "Aarav",
                listOf(
                    "Are we still on for tonight?",
                    "I can be there by eight.",
                    "Tell me when you leave."
                ),
                null,
                false,
                1
            )
            states.request(KEY_MESSAGE, IslandState.MESSAGE, IslandViewController.KIND_MESSAGE)
            handler.removeCallbacks(hideMessage)
            handler.postDelayed(hideMessage, 3600L)
        }
    }

    fun testGlimpse() {
        onMain {
            if (!::controller.isInitialized) return@onMain
            showGlimpse("🔦", "Flashlight on", "Tap to turn it off", "Turn Off", 4000L)
        }
    }

    // ------------------------------------------------- built-in utilities

    fun startRest(seconds: Int) {
        onMain {
            restAlerted = false
            liveExpanded = KIND_UTIL
            UtilityManager.startRest(seconds)
        }
    }

    fun startParking(minutes: Int, note: String) {
        onMain {
            liveExpanded = KIND_UTIL
            UtilityManager.startParking(minutes, note)
        }
    }

    fun pinNote(text: String) {
        onMain {
            liveExpanded = KIND_PINNED
            UtilityManager.pin(text)
        }
    }

    /** State previews for the app screen. Nothing is sent to other apps. */
    fun preview(which: String) {
        onMain {
            if (!::controller.isInitialized) return@onMain
            states.clear(KEY_TEST)
            when (which) {
                "spotify" -> {
                    controller.setMedia("Midnight City", "M83", null, true)
                    mediaExpanded = true
                    states.request(KEY_TEST, IslandState.EXPANDED, IslandViewController.KIND_MEDIA)
                }
                "call" -> {
                    controller.setCall("Aarav", "mobile", null, true)
                    controller.setCallControls(false, false)
                    states.request(KEY_TEST, IslandState.CALL_INCOMING, IslandViewController.KIND_CALL)
                }
                "uber" -> {
                    controller.setLive(
                        LiveCard(
                            iconRes = R.drawable.ic_ride, accent = WHITE, label = "UBER",
                            title = "Driver arriving in 4 min",
                            subtitle = "Silver Honda City - MH 12 AB 1234",
                            value = "4 min", progress = 0.35f,
                            actions = listOf(LiveAction("Open", WHITE))
                        )
                    )
                    states.request(KEY_TEST, IslandState.RIDE_EXPANDED, KIND_RIDE)
                }
                "charging" -> {
                    testCharging()
                    return@onMain
                }
                "shazam" -> {
                    controller.setLive(
                        LiveCard(
                            iconRes = R.drawable.ic_shazam, accent = CYAN, label = "SHAZAM",
                            title = "Blinding Lights", subtitle = "The Weeknd", value = "♪",
                            actions = listOf(LiveAction("Open", CYAN, true))
                        )
                    )
                    states.request(KEY_TEST, IslandState.SHAZAM_EXPANDED, KIND_SHAZAM)
                }
                else -> return@onMain
            }
            handler.removeCallbacks(hideTest)
            handler.postDelayed(hideTest, 8000L)
        }
    }

    fun onCalibrationChanged() {
        onMain { if (::controller.isInitialized) controller.updateCalibration() }
    }

    private fun toast(text: String) {
        android.widget.Toast.makeText(this, text, android.widget.Toast.LENGTH_LONG).show()
    }

    private fun currentBattery(): Int {
        return try {
            (getSystemService(BATTERY_SERVICE) as android.os.BatteryManager)
                .getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY)
                .coerceIn(0, 100)
        } catch (e: Exception) {
            50
        }
    }

    companion object {
        private const val TAG = "IslandService"
        private const val KEY_PRIMARY = "primary"
        private const val KEY_TEST = "test"
        private const val KEY_HOTSPOT = "hotspot"
        private const val KEY_TORCH = "torch"
        private const val KEY_MAP = "map"
        private const val KEY_RINGER = "ringer"
        private const val SYSTEM_UI = "com.android.systemui"
        private val SHADE_CLASSES = arrayOf("NotificationShade", "QuickSettings", "Shade")
        private const val KEY_MESSAGE_COUNT = "message_count"
        private const val KEY_CHARGING = "charging"
        private const val KEY_BLUETOOTH = "bluetooth"
        private const val KEY_GLIMPSE = "glimpse"
        private const val KEY_MESSAGE = "message"
        private const val KEY_MESSAGE_EXPAND = "message_expand"
        private const val KEY_QUICK = "quick"
        private const val KEY_MIN = "min"
        private const val KEY_ALARM = "live_alarm"
        private const val KEY_SCREENREC = "live_screenrec"
        private const val KEY_UTIL = "live_util"
        private const val KEY_STOPWATCH = "live_stopwatch"
        private const val KEY_RIDE = "live_ride"
        private const val KEY_SHAZAM = "live_shazam"
        private const val KEY_WORKOUT = "live_workout"
        private const val KEY_SCORE = "live_score"
        private const val KEY_FILE = "live_file"
        private const val KEY_PINNED = "live_pinned"

        private const val KIND_MIN = "standby"
        private const val KIND_ALARM = "alarm"
        private const val KIND_SCREENREC = "screenrec"
        private const val KIND_UTIL = "util"
        private const val KIND_STOPWATCH = "stopwatch"
        private const val KIND_RIDE = "ride"
        private const val KIND_SHAZAM = "shazam"
        private const val KIND_WORKOUT = "workout"
        private const val KIND_SCORE = "score"
        private const val KIND_FILE = "file"
        private const val KIND_PINNED = "pinned"

        private val LIVE_KEYS = listOf(
            KEY_ALARM, KEY_SCREENREC, KEY_UTIL, KEY_STOPWATCH, KEY_RIDE,
            KEY_SHAZAM, KEY_WORKOUT, KEY_SCORE, KEY_FILE, KEY_PINNED
        )

        private val WHITE = 0xFFFFFFFF.toInt()
        private val AMBER = 0xFFFF9F0A.toInt()
        private val RED = 0xFFFF453A.toInt()
        private val GREEN = 0xFF30D158.toInt()
        private val CYAN = 0xFF32ADE6.toInt()
        private val BLUE = 0xFF0A84FF.toInt()

        private val VIDEO_PACKAGES = setOf(
            "com.google.android.youtube",
            "com.netflix.mediaclient",
            "com.amazon.avod.thirdpartyclient",
            "com.hotstar.android",
            "com.disney.disneyplus",
            "com.zhiliaoapp.musically",
            "org.videolan.vlc",
            "com.mxtech.videoplayer.ad"
        )

        @Volatile
        var instance: IslandService? = null
            private set
    }
}
