package com.buffy.dynamicisland

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Outline
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.SystemClock
import android.os.Looper
import android.text.InputType
import android.text.TextUtils
import android.util.DisplayMetrics
import android.util.Log
import android.view.Display
import android.view.GestureDetector
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.dynamicanimation.animation.FloatPropertyCompat
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import kotlin.math.min
import kotlin.math.roundToInt

/** One entry of the quick call bar. */
data class QuickContact(val name: String, val avatar: Bitmap?)

/** The small side bubble next to the pill. */
data class BubbleData(val kind: String, val avatar: Bitmap?, val glyph: String, val iconRes: Int? = null)

/**
 * Owns the floating pill: builds the views, the overlay window, the spring
 * animations, the touch gestures and every content update.
 */
class IslandViewController(
    private val context: Context,
    private val prefs: IslandPrefs,
    private val callback: Callback
) {

    interface Callback {
        fun onExpand()
        fun onCollapse()
        fun onLongPress()
        fun onQuickCallBar()
        fun onPrevious()
        fun onPlayPause()
        fun onNext()
        fun onSeekTo(positionMs: Long)
        fun onToggleFavorite()
        fun onAudioOutput()
        fun onMessageTap()
        fun onMessageDismiss()
        fun onReply(text: String)
        fun onOpenChat()
        fun onAcceptCall()
        fun onDeclineCall()
        fun onHangUp()
        fun onToggleMute()
        fun onToggleSpeaker()
        fun onCallExpand()
        fun onCallCollapse()
        fun onQuickContact(index: Int)
        fun onAddQuickContact()
        fun onTimerTap()
        fun onTimerPause()
        fun onTimerResume()
        fun onTimerCancel()
        fun onSwapLayers()
        fun onGlimpseAction()
        fun onMessageCollapse()
        fun onHotspotTap()
        fun onHotspotSettings()
        fun onTorchTap()
        fun onTorchOff()
        fun onRingerToggle()
        fun onMapTap()
        fun onMapAction(index: Int)
        fun onCallAudioOutput()
        fun onSwipe(direction: Int)
        fun onStandbyRestore()
        fun onOpenApp()
        fun onLiveTap()
        fun onLiveCollapse()
        fun onLiveAction(index: Int)
        fun onTorchLevel(level: Int)
    }

    private val tag = "IslandView"
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val displayManager = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
    // Live screen size for the current rotation. Refreshed on every layout.
    private val metrics = DisplayMetrics().apply { setTo(context.resources.displayMetrics) }
    private var cutoutBounds: Rect? = null
    private var bubbleOnLeft = false
    private var lastPillLeft = 0f
    private var lastPillTop = 0f

    // Tight fit around the pill, plus a little room for the shadow.
    private val pad = dp(12f)

    private val root = FrameLayout(context)
    private val pill = FrameLayout(context)
    private val content = FrameLayout(context)
    private val background = GradientDrawable()

    private lateinit var compactRow: LinearLayout
    private lateinit var mediaCard: LinearLayout
    private lateinit var chargingCard: LinearLayout
    private lateinit var bluetoothCard: LinearLayout
    private lateinit var messagePill: LinearLayout
    private lateinit var messageCard: LinearLayout
    private lateinit var callIncomingCard: LinearLayout
    private lateinit var callCompactRow: LinearLayout
    private lateinit var callCard: LinearLayout
    private lateinit var quickBar: LinearLayout
    private lateinit var timerPill: LinearLayout
    private lateinit var timerCard: LinearLayout
    private lateinit var glimpseCard: LinearLayout
    private lateinit var ringerPill: LinearLayout
    private lateinit var torchPill: LinearLayout
    private lateinit var torchCard: LinearLayout
    private lateinit var hotspotPill: LinearLayout
    private lateinit var hotspotCard: LinearLayout
    private lateinit var mapPill: LinearLayout
    private lateinit var mapCard: LinearLayout
    private lateinit var messageCountPill: LinearLayout
    private lateinit var livePill: LinearLayout
    private lateinit var liveCard: LinearLayout
    private lateinit var standbyPill: LinearLayout
    private val livePillIcon = ImageView(context)
    private val livePillValue = TextView(context)
    private val liveCardIcon = ImageView(context)
    private val liveLabel = TextView(context)
    private val liveTitle = TextView(context)
    private val liveSubtitle = TextView(context)
    private val liveCardValue = TextView(context)
    private val liveBarTrack = LinearLayout(context)
    private val liveBarFill = View(context)
    private val liveBarRest = View(context)
    private val liveActionsRow = LinearLayout(context)
    private val mapActionsRow = LinearLayout(context)
    private val callAudioButton = FrameLayout(context)
    private val torchSlider = ProgressSliderView(context)
    private val torchSliderBox = LinearLayout(context)
    private val privacyBox = LinearLayout(context)
    private val cameraDot = View(context)
    private val micDot = View(context)
    private var liveData: LiveCard? = null
    private var liveHasActions = false
    private var liveHasProgress = false
    private var livePulse: android.animation.ObjectAnimator? = null
    private var mapActionCount = 0
    private var torchMaxLevel = 1

    private val batteryIcon = ImageView(context)
    private val ringerIcon = ImageView(context)
    private val ringerLabel = TextView(context)
    private val ringerValue = TextView(context)
    private val ringerBadge = TextView(context)
    private val torchIcon = ImageView(context)
    private val hotspotIcon = ImageView(context)
    private val hotspotCardTitle = TextView(context)
    private val hotspotCardState = TextView(context)
    private val mapIcon = ImageView(context)
    private val mapDistancePill = TextView(context)
    private val mapIconBig = ImageView(context)
    private val mapDistanceText = TextView(context)
    private val mapStreetText = TextView(context)
    private val mapEtaText = TextView(context)
    private val timerPauseButton = FrameLayout(context)

    private val timerText = TextView(context)
    private val timerBig = TextView(context)
    private val glimpseIcon = ImageView(context)
    private val glimpseTitle = TextView(context)
    private val glimpseSubtitle = TextView(context)
    private val glimpseAction = TextView(context)

    private val bubbleRoot = FrameLayout(context)
    private val bubbleCircle = FrameLayout(context)
    private val bubbleAvatar = AvatarView(context)
    private val bubbleGlyph = TextView(context)
    private val bubbleIcon = ImageView(context)
    private var groupShift = 0f
    private var bubbleAttached = false
    private var bubbleData: BubbleData? = null
    private var ducked = false
    private var shadeOpen = false

    // Media.
    private val artSmall = ImageView(context)
    private val waveSmall = MusicWaveView(context)
    private val artBig = ImageView(context)
    private val titleView = TextView(context)
    private val artistView = TextView(context)
    private val waveBig = MusicWaveView(context)
    private val elapsedView = TextView(context)
    private val totalView = TextView(context)
    private val seekBar = ProgressSliderView(context)
    private val favoriteButton = ImageView(context)
    private val previousButton = ImageView(context)
    private val playButton = ImageView(context)
    private val nextButton = ImageView(context)
    private val outputButton = ImageView(context)

    private val chargePercent = TextView(context)
    private val bluetoothRing = RingView(context)
    private val buds = EarbudsView(context)
    private val bluetoothName = TextView(context)
    private val bluetoothPercent = TextView(context)

    private val messageAvatar = AvatarView(context)
    private val messageBadge = View(context)
    private val messageSender = TextView(context)
    private val messagePreview = TextView(context)
    private val messageCardAvatar = AvatarView(context)
    private val messageCardName = TextView(context)
    private val messageCardHeader = TextView(context)
    private val messageCardDot = View(context)
    private val messageChevron = TextView(context)
    private val messageLinesBox = LinearLayout(context)
    private val messageLines = ArrayList<TextView>()
    private val messageNow = TextView(context)
    private val messageCountDot = View(context)
    private val messageCountText = TextView(context)
    private val messageReplyRow = LinearLayout(context)
    private val replyInput = EditText(context)
    private val sendButton = TextView(context)
    private val openChatButton = TextView(context)

    private val callAvatar = AvatarView(context)
    private val callName = TextView(context)
    private val callSource = TextView(context)
    private val callSubtitle = TextView(context)
    private val acceptButton = FrameLayout(context)
    private val declineButton = FrameLayout(context)
    private val callTimerSmall = TextView(context)
    private val callWave = WaveformView(context)
    private val callCardName = TextView(context)
    private val callTimer = TextView(context)
    private val muteButton = FrameLayout(context)
    private val speakerButton = FrameLayout(context)
    private val hangUpButton = FrameLayout(context)

    private val quickAvatars = ArrayList<AvatarView>()
    private val quickNames = ArrayList<TextView>()
    private val quickEmpty = ArrayList<TextView>()

    private var currentState = IslandState.HIDDEN
    private var currentKind: String? = null
    private var attached = false

    private var currentWidth = dp(20f)
    private var currentHeight = dp(20f)
    private var currentRadius = dp(10f)

    private val springs = HashMap<String, SpringAnimation>()
    private var keyboardOpen = false
    private var favorite = false

    private var lastStateChange = 0L

    /** Views to switch on at the end of a collapse fade. */
    private var pendingVisibility: Array<Pair<View, Boolean>>? = null

    private val ticker = Handler(Looper.getMainLooper())
    private val progressTick = object : Runnable {
        override fun run() {
            if (currentState == IslandState.EXPANDED && MediaManager.title.isNotEmpty()) {
                setProgress(MediaManager.positionNow(), MediaManager.durationMs)
                ticker.postDelayed(this, 500)
            }
        }
    }

    private val pillOutline = object : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) {
            outline.setRoundRect(0, 0, view.width, view.height, currentRadius)
        }
    }

    private val params = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
        PixelFormat.TRANSLUCENT
    ).apply {
        // Centred anchor: the window grows and shrinks around the cutout, so
        // it can never pull to one side while the pill resizes.
        gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN
        layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        } else {
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // 0 = ignore every inset, so the window still reaches the cutout.
            fitInsetsTypes = 0
        }
    }

    /** One window resize per state change; the pill animates inside it. */
    private val settleLayout = Runnable { maybeSettleWindow() }

    /** Shows the new content, then fades it in after the collapse fade. */
    private val fadeContentBack = Runnable {
        content.animate().cancel()
        pendingVisibility?.let { showOnly(*it) }
        pendingVisibility = null
        content.alpha = 0f
        if (currentState != IslandState.HIDDEN) {
            content.animate().alpha(1f).setDuration(130)
                .setInterpolator(DecelerateInterpolator()).start()
        }
    }

    private val widthProperty = object : FloatPropertyCompat<View>("islandWidth") {
        override fun getValue(view: View): Float = currentWidth
        override fun setValue(view: View, value: Float) {
            currentWidth = value.coerceAtLeast(dp(1f))
            applySize()
        }
    }

    private val heightProperty = object : FloatPropertyCompat<View>("islandHeight") {
        override fun getValue(view: View): Float = currentHeight
        override fun setValue(view: View, value: Float) {
            currentHeight = value.coerceAtLeast(dp(1f))
            applySize()
        }
    }

    private val radiusProperty = object : FloatPropertyCompat<View>("islandRadius") {
        override fun getValue(view: View): Float = currentRadius
        override fun setValue(view: View, value: Float) {
            currentRadius = value.coerceAtLeast(0f)
            background.cornerRadius = currentRadius
            pill.invalidateOutline()
        }
    }

    private val scaleProperty = object : FloatPropertyCompat<View>("islandScale") {
        override fun getValue(view: View): Float = pill.scaleX
        override fun setValue(view: View, value: Float) {
            pill.scaleX = value
            pill.scaleY = value
        }
    }

    private val gestures = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean = true

        override fun onSingleTapUp(e: MotionEvent): Boolean {
            when (currentState) {
                IslandState.COMPACT ->
                    if (prefs.gestureStyle == 1) callback.onOpenApp() else callback.onExpand()
                IslandState.TIMER -> callback.onTimerTap()
                IslandState.CALL_ONGOING -> callback.onCallExpand()
                IslandState.STANDBY -> callback.onStandbyRestore()
                IslandState.SHAZAM, IslandState.RIDE, IslandState.WORKOUT,
                IslandState.SCORE, IslandState.FILE, IslandState.SCREENREC,
                IslandState.STOPWATCH, IslandState.PINNED, IslandState.ALARM ->
                    callback.onLiveTap()
                IslandState.SHAZAM_EXPANDED, IslandState.RIDE_EXPANDED,
                IslandState.WORKOUT_EXPANDED, IslandState.SCORE_EXPANDED,
                IslandState.FILE_EXPANDED, IslandState.SCREENREC_EXPANDED,
                IslandState.STOPWATCH_EXPANDED, IslandState.PINNED_EXPANDED,
                IslandState.ALARM_EXPANDED -> callback.onLiveCollapse()
                IslandState.MESSAGE, IslandState.MESSAGE_COUNT -> callback.onMessageTap()
                IslandState.MESSAGE_EXPANDED -> callback.onMessageDismiss()
                IslandState.EXPANDED -> callback.onCollapse()
                IslandState.TIMER_EXPANDED -> callback.onCollapse()
                IslandState.TORCH -> callback.onTorchTap()
                IslandState.TORCH_EXPANDED -> callback.onCollapse()
                IslandState.HOTSPOT -> callback.onHotspotTap()
                IslandState.HOTSPOT_EXPANDED -> callback.onCollapse()
                IslandState.MAP, IslandState.MAP_EXPANDED -> callback.onMapTap()
                IslandState.CALL_ONGOING_EXPANDED -> callback.onCallCollapse()
                IslandState.QUICK_CALL -> callback.onCollapse()
                else -> Unit
            }
            return true
        }

        override fun onLongPress(e: MotionEvent) {
            // iOS style: hold expands the compact pill.
            if (prefs.gestureStyle == 1 && currentState == IslandState.COMPACT) {
                callback.onExpand()
            } else {
                callback.onLongPress()
            }
        }

        override fun onFling(
            e1: MotionEvent?,
            e2: MotionEvent,
            velocityX: Float,
            velocityY: Float
        ): Boolean {
            val start = e1 ?: return false
            val dx = e2.x - start.x
            // A sideways swipe cycles the active activities.
            if (kotlin.math.abs(dx) > dp(30f) &&
                kotlin.math.abs(velocityX) > kotlin.math.abs(velocityY) * 1.4f
            ) {
                callback.onSwipe(if (dx > 0) 1 else -1)
                return true
            }
            val dy = start.y - e2.y
            if (dy < -dp(30f) && velocityY > 300f) {
                callback.onQuickCallBar()
                return true
            }
            if (dy > dp(24f) && velocityY < -300f) {
                collapseCurrent()
                return true
            }
            return false
        }
    })

    init {
        refreshDisplay()
        buildViews()
        render(IslandState.HIDDEN, null, animate = false)
    }

    // ------------------------------------------------------------- builders

    private fun buildViews() {
        background.setColor(Color.BLACK)
        background.setStroke(0, HAIRLINE)
        background.cornerRadius = currentRadius

        root.setPadding(pad.roundToInt(), pad.roundToInt(), pad.roundToInt(), pad.roundToInt())
        root.clipChildren = false
        root.clipToPadding = false
        root.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_OUTSIDE -> {
                    // A window resize can echo the same touch as an outside touch.
                    if (SystemClock.uptimeMillis() - lastStateChange > 300L) collapseCurrent()
                    true
                }
                MotionEvent.ACTION_DOWN -> {
                    pressIn()
                    gestures.onTouchEvent(event)
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    pressOut()
                    gestures.onTouchEvent(event)
                    true
                }
                else -> {
                    gestures.onTouchEvent(event)
                    true
                }
            }
        }

        pill.background = background
        pill.clipChildren = true
        pill.clipToOutline = false
        pill.outlineProvider = pillOutline
        pill.elevation = dp(8f)
        // Always centred, so a width change grows both sides equally.
        pill.layoutParams = FrameLayout.LayoutParams(
            currentWidth.roundToInt(),
            currentHeight.roundToInt(),
            Gravity.TOP or Gravity.CENTER_HORIZONTAL
        )
        pill.pivotX = currentWidth / 2f
        pill.pivotY = 0f

        content.outlineProvider = pillOutline
        content.clipToOutline = true
        content.layoutParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )

        compactRow = buildCompactRow()
        mediaCard = buildMediaCard()
        chargingCard = buildChargingCard()
        bluetoothCard = buildBluetoothCard()
        messagePill = buildMessagePill()
        messageCard = buildMessageCard()
        callIncomingCard = buildCallIncomingCard()
        callCompactRow = buildCallCompactRow()
        callCard = buildCallCard()
        quickBar = buildQuickBar()
        timerPill = buildTimerPill()
        timerCard = buildTimerCard()
        glimpseCard = buildGlimpseCard()
        messageCountPill = buildMessageCountPill()
        ringerPill = buildRingerPill()
        torchPill = buildTorchPill()
        torchCard = buildTorchCard()
        hotspotPill = buildHotspotPill()
        hotspotCard = buildHotspotCard()
        mapPill = buildMapPill()
        mapCard = buildMapCard()
        livePill = buildLivePill()
        liveCard = buildLiveCard()
        standbyPill = buildStandbyPill()

        content.addView(compactRow)
        content.addView(timerPill)
        content.addView(timerCard)
        content.addView(glimpseCard)
        content.addView(mediaCard)
        content.addView(chargingCard)
        content.addView(bluetoothCard)
        content.addView(messagePill)
        content.addView(messageCountPill)
        content.addView(messageCard)
        content.addView(callIncomingCard)
        content.addView(callCompactRow)
        content.addView(callCard)
        content.addView(quickBar)
        content.addView(ringerPill)
        content.addView(torchPill)
        content.addView(torchCard)
        content.addView(hotspotPill)
        content.addView(hotspotCard)
        content.addView(mapPill)
        content.addView(mapCard)
        content.addView(livePill)
        content.addView(liveCard)
        content.addView(standbyPill)
        pill.addView(content)
        buildPrivacyDots()
        pill.addView(privacyBox)
        root.addView(pill)
        buildBubble()
    }

    private fun buildCompactRow(): LinearLayout {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dpInt(6f), 0, dpInt(8f), 0)
            layoutParams = fill()
        }

        val left = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
        }
        artSmall.layoutParams = FrameLayout.LayoutParams(dpInt(24f), dpInt(24f), Gravity.CENTER)
        artSmall.clipToOutline = true
        artSmall.background = roundedArt(dp(12f))
        artSmall.scaleType = ImageView.ScaleType.CENTER_CROP
        left.addView(artSmall)

        val cameraGap = View(context).apply {
            layoutParams = LinearLayout.LayoutParams(dpInt(26f), 1)
        }

        val right = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
        }
        waveSmall.layoutParams = FrameLayout.LayoutParams(dpInt(26f), dpInt(16f), Gravity.CENTER)
        right.addView(waveSmall)

        row.addView(left)
        row.addView(cameraGap)
        row.addView(right)
        return row
    }

    private fun buildMediaCard(): LinearLayout {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dpInt(20f), dpInt(18f), dpInt(20f), dpInt(14f))
            layoutParams = fill()
        }

        // Top row: cover art, song and artist, live wave.
        val top = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        artBig.layoutParams = LinearLayout.LayoutParams(dpInt(58f), dpInt(58f)).apply {
            rightMargin = dpInt(14f)
        }
        artBig.clipToOutline = true
        artBig.background = roundedArt(dp(14f))
        artBig.scaleType = ImageView.ScaleType.CENTER_CROP
        top.addView(artBig)

        val texts = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        titleView.apply {
            setTextColor(Color.WHITE)
            textSize = 17f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.MARQUEE
            marqueeRepeatLimit = -1
            isSingleLine = true
            isSelected = true
            setHorizontallyScrolling(true)
        }
        artistView.apply {
            setTextColor(GRAY)
            textSize = 14f
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dpInt(3f), 0, 0)
        }
        texts.addView(titleView)
        texts.addView(artistView)
        top.addView(texts)

        waveBig.layoutParams = LinearLayout.LayoutParams(dpInt(30f), dpInt(24f)).apply {
            leftMargin = dpInt(10f)
        }
        top.addView(waveBig)
        card.addView(top)

        // Middle row: elapsed time, scrubber, total time.
        val seekRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dpInt(24f)
            ).apply { topMargin = dpInt(14f) }
        }
        configureTime(elapsedView, Gravity.START)
        elapsedView.layoutParams = LinearLayout.LayoutParams(dpInt(36f), ViewGroup.LayoutParams.WRAP_CONTENT)
        elapsedView.text = "0:00"
        seekRow.addView(elapsedView)

        seekBar.layoutParams = LinearLayout.LayoutParams(0, dpInt(24f), 1f).apply {
            leftMargin = dpInt(10f)
            rightMargin = dpInt(10f)
        }
        seekBar.onChanged = { fraction ->
            elapsedView.text = formatClock((fraction * MediaManager.durationMs).toLong())
        }
        seekBar.onFinished = { fraction ->
            if (MediaManager.durationMs > 0L) {
                callback.onSeekTo((fraction * MediaManager.durationMs).toLong())
            }
        }
        seekRow.addView(seekBar)

        configureTime(totalView, Gravity.END)
        totalView.layoutParams = LinearLayout.LayoutParams(dpInt(36f), ViewGroup.LayoutParams.WRAP_CONTENT)
        totalView.text = "0:00"
        seekRow.addView(totalView)
        card.addView(seekRow)

        // Bottom row: like, previous, play, next, output.
        val controls = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dpInt(46f)
            ).apply { topMargin = dpInt(4f) }
        }

        favoriteButton.apply {
            configureIcon(this, dpInt(46f), dpInt(22f))
            setImageResource(R.drawable.ic_ios_heart_outline)
            setOnClickListener { callback.onToggleFavorite() }
        }
        controls.addView(favoriteButton)

        previousButton.apply {
            configureIcon(this, dpInt(46f), dpInt(26f))
            setImageResource(R.drawable.ic_ios_prev)
            setOnClickListener { callback.onPrevious() }
        }
        controls.addView(previousButton)

        playButton.apply {
            configureIcon(this, dpInt(46f), dpInt(32f))
            setImageResource(R.drawable.ic_ios_play)
            setOnClickListener { callback.onPlayPause() }
        }
        controls.addView(playButton)

        nextButton.apply {
            configureIcon(this, dpInt(46f), dpInt(26f))
            setImageResource(R.drawable.ic_ios_next)
            setOnClickListener { callback.onNext() }
        }
        controls.addView(nextButton)

        outputButton.apply {
            configureIcon(this, dpInt(46f), dpInt(22f))
            setImageResource(R.drawable.ic_ios_audio_output)
            setOnClickListener { callback.onAudioOutput() }
        }
        controls.addView(outputButton)

        card.addView(controls)
        return card
    }

    private fun configureIcon(view: ImageView, touch: Int, icon: Int) {
        view.apply {
            layoutParams = LinearLayout.LayoutParams(0, touch, 1f)
            scaleType = ImageView.ScaleType.FIT_CENTER
            setColorFilter(Color.WHITE)
            val side = ((touch - icon) / 2f).roundToInt().coerceAtLeast(0)
            setPadding(0, side, 0, side)
            isClickable = true
            isFocusable = true
            setOnTouchListener { v, event ->
                if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                    v.animate().scaleX(0.88f).scaleY(0.88f).setDuration(80).start()
                } else if (event.actionMasked == MotionEvent.ACTION_UP ||
                    event.actionMasked == MotionEvent.ACTION_CANCEL
                ) {
                    v.animate().scaleX(1f).scaleY(1f).setDuration(160).start()
                }
                false
            }
        }
    }

    private fun configureTime(view: TextView, gravity: Int) {
        view.apply {
            setTextColor(GRAY)
            textSize = 11f
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            this.gravity = gravity
            maxLines = 1
            fontFeatureSettings = "tnum"
        }
    }

    private fun buildChargingCard(): LinearLayout {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dpInt(18f), dpInt(10f), dpInt(16f), dpInt(10f))
            layoutParams = fill()
        }

        card.addView(TextView(context).apply {
            text = "Charging"
            setTextColor(Color.WHITE)
            textSize = 17f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })

        chargePercent.apply {
            setTextColor(GREEN)
            textSize = 15f
            fontFeatureSettings = "tnum"
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        card.addView(chargePercent)

        batteryIcon.apply {
            setImageResource(R.drawable.ic_ios_battery)
            layoutParams = LinearLayout.LayoutParams(dpInt(26f), dpInt(14f)).apply {
                leftMargin = dpInt(7f)
            }
        }
        card.addView(batteryIcon)
        return card
    }

    private fun buildBluetoothCard(): LinearLayout {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dpInt(18f), dpInt(10f), dpInt(18f), dpInt(10f))
            layoutParams = fill()
        }

        buds.layoutParams = LinearLayout.LayoutParams(dpInt(32f), dpInt(38f)).apply {
            rightMargin = dpInt(14f)
        }
        card.addView(buds)

        val texts = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        bluetoothName.apply {
            setTextColor(Color.WHITE)
            textSize = 17f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        bluetoothPercent.apply {
            setTextColor(GRAY)
            textSize = 14f
            fontFeatureSettings = "tnum"
        }
        texts.addView(bluetoothName)
        texts.addView(bluetoothPercent)
        card.addView(texts)

        bluetoothRing.layoutParams = LinearLayout.LayoutParams(dpInt(32f), dpInt(32f)).apply {
            leftMargin = dpInt(8f)
        }
        bluetoothRing.ringColor = Color.WHITE
        card.addView(bluetoothRing)
        return card
    }

    private fun buildMessagePill(): LinearLayout {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dpInt(10f), 0, dpInt(14f), 0)
            layoutParams = fill()
        }

        val frame = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(dpInt(44f), dpInt(44f))
        }
        messageAvatar.layoutParams = FrameLayout.LayoutParams(dpInt(36f), dpInt(36f), Gravity.CENTER)
        frame.addView(messageAvatar)

        messageBadge.layoutParams = FrameLayout.LayoutParams(
            dpInt(14f), dpInt(14f), Gravity.BOTTOM or Gravity.END
        ).apply {
            rightMargin = dpInt(2f)
            bottomMargin = dpInt(2f)
        }
        messageBadge.background = badgeDrawable(false)
        frame.addView(messageBadge)
        row.addView(frame)

        val texts = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                leftMargin = dpInt(10f)
            }
        }
        messageSender.apply {
            setTextColor(Color.WHITE)
            textSize = 15f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        messagePreview.apply {
            setTextColor(GRAY)
            textSize = 13f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dpInt(2f), 0, 0)
        }
        texts.addView(messageSender)
        texts.addView(messagePreview)
        row.addView(texts)

        messageNow.apply {
            text = "now"
            setTextColor(GRAY)
            textSize = 11f
            setPadding(dpInt(6f), 0, 0, 0)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dpInt(2f) }
        }
        row.addView(messageNow)
        return row
    }

    private fun buildMessageCard(): LinearLayout {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dpInt(18f), dpInt(16f), dpInt(18f), dpInt(14f))
            layoutParams = fill()
        }

        // Header: app dot, "Instagram • now" and the collapse chevron.
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        messageCardDot.layoutParams = LinearLayout.LayoutParams(dpInt(9f), dpInt(9f)).apply {
            rightMargin = dpInt(7f)
        }
        messageCardDot.background = badgeDrawable(false)
        header.addView(messageCardDot)

        messageCardHeader.apply {
            setTextColor(GRAY)
            textSize = 12f
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        header.addView(messageCardHeader)

        messageChevron.apply {
            text = "^"
            setTextColor(GRAY)
            textSize = 16f
            gravity = Gravity.CENTER
            setPadding(dpInt(12f), 0, dpInt(2f), dpInt(5f))
            isClickable = true
            isFocusable = true
            setOnClickListener { callback.onMessageCollapse() }
        }
        header.addView(messageChevron)
        card.addView(header)

        // Body: photo, sender name and the last message lines.
        val body = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dpInt(10f) }
        }
        messageCardAvatar.layoutParams = LinearLayout.LayoutParams(dpInt(40f), dpInt(40f)).apply {
            rightMargin = dpInt(12f)
        }
        body.addView(messageCardAvatar)

        val names = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        messageCardName.apply {
            setTextColor(Color.WHITE)
            textSize = 16f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        names.addView(messageCardName)

        messageLinesBox.apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dpInt(4f), 0, 0)
        }
        for (index in 0 until 5) {
            val line = TextView(context).apply {
                setTextColor(Color.parseColor("#F2F2F7"))
                textSize = 14f
                setLineSpacing(dp(2f).toFloat(), 1f)
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                visibility = View.GONE
            }
            messageLines.add(line)
            messageLinesBox.addView(line)
        }
        names.addView(messageLinesBox)
        body.addView(names)
        card.addView(body)

        messageReplyRow.apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        replyInput.apply {
            hint = "Reply"
            setHintTextColor(GRAY)
            setTextColor(Color.WHITE)
            textSize = 15f
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            imeOptions = EditorInfo.IME_ACTION_SEND
            maxLines = 1
            background = round(Color.parseColor("#2C2C2E"), dp(18f))
            setPadding(dpInt(14f), dpInt(4f), dpInt(14f), dpInt(4f))
            layoutParams = LinearLayout.LayoutParams(0, dpInt(40f), 1f)
            setOnClickListener { activateReplyInput() }
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_SEND) {
                    sendReply()
                    true
                } else {
                    false
                }
            }
        }
        messageReplyRow.addView(replyInput)

        sendButton.apply {
            text = "Send"
            setTextColor(Color.BLACK)
            textSize = 13f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
            background = round(Color.WHITE, dp(18f))
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(dpInt(56f), dpInt(40f)).apply {
                leftMargin = dpInt(8f)
            }
            setOnClickListener { sendReply() }
        }
        messageReplyRow.addView(sendButton)

        openChatButton.apply {
            text = "Open"
            setTextColor(Color.WHITE)
            textSize = 13f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
            background = round(Color.parseColor("#2C2C2E"), dp(18f))
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(dpInt(50f), dpInt(40f)).apply {
                leftMargin = dpInt(8f)
            }
            setOnClickListener { callback.onOpenChat() }
        }
        messageReplyRow.addView(openChatButton)

        messageReplyRow.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            dpInt(40f)
        ).apply { topMargin = dpInt(10f) }
        card.addView(messageReplyRow)
        return card
    }

    private fun buildCallIncomingCard(): LinearLayout {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dpInt(20f), dpInt(8f), dpInt(16f), dpInt(8f))
            layoutParams = fill()
        }

        callAvatar.layoutParams = LinearLayout.LayoutParams(dpInt(46f), dpInt(46f)).apply {
            rightMargin = dpInt(12f)
        }
        card.addView(callAvatar)

        val texts = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        callSource.apply {
            setTextColor(GRAY)
            textSize = 12f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        callName.apply {
            setTextColor(Color.WHITE)
            textSize = 17f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.MARQUEE
            marqueeRepeatLimit = -1
            isSingleLine = true
            isSelected = true
            setPadding(0, dpInt(1f), 0, 0)
        }
        callSubtitle.apply {
            setTextColor(GRAY)
            textSize = 13f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dpInt(2f), 0, 0)
        }
        texts.addView(callSource)
        texts.addView(callName)
        texts.addView(callSubtitle)
        card.addView(texts)

        configureCallCircle(declineButton, dpInt(46f), "#FF3B30", R.drawable.ic_ios_call_decline) {
            callback.onDeclineCall()
        }
        configureCallCircle(acceptButton, dpInt(46f), "#34C759", R.drawable.ic_ios_call_accept) {
            callback.onAcceptCall()
        }
        val declineParams = LinearLayout.LayoutParams(dpInt(46f), dpInt(46f)).apply {
            leftMargin = dpInt(9f)
            rightMargin = dpInt(4f)
        }
        declineButton.layoutParams = declineParams
        acceptButton.layoutParams = LinearLayout.LayoutParams(dpInt(46f), dpInt(46f)).apply {
            leftMargin = dpInt(4f)
        }
        card.addView(declineButton)
        card.addView(acceptButton)
        return card
    }

    private fun configureCallCircle(
        frame: FrameLayout,
        size: Int,
        color: String,
        icon: Int,
        onClick: () -> Unit
    ) {
        frame.apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor(color))
            }
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
            setOnTouchListener { v, event ->
                if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                    v.animate().scaleX(0.9f).scaleY(0.9f).setDuration(80).start()
                    v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                } else if (event.actionMasked == MotionEvent.ACTION_UP ||
                    event.actionMasked == MotionEvent.ACTION_CANCEL
                ) {
                    v.animate().scaleX(1f).scaleY(1f).setDuration(180).start()
                }
                false
            }
        }
        val image = ImageView(context).apply {
            setImageResource(icon)
            layoutParams = FrameLayout.LayoutParams(dpInt(24f), dpInt(24f), Gravity.CENTER)
        }
        frame.removeAllViews()
        frame.addView(image)
    }

    private fun buildCallCompactRow(): LinearLayout {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dpInt(14f), 0, dpInt(14f), 0)
            layoutParams = fill()
        }

        callWave.layoutParams = LinearLayout.LayoutParams(dpInt(24f), dpInt(15f)).apply {
            rightMargin = dpInt(9f)
        }
        row.addView(callWave)

        callTimerSmall.apply {
            text = "0:00"
            setTextColor(Color.WHITE)
            textSize = 13f
            fontFeatureSettings = "tnum"
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        row.addView(callTimerSmall)
        return row
    }

    private fun buildCallCard(): LinearLayout {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dpInt(20f), dpInt(16f), dpInt(20f), dpInt(16f))
            layoutParams = fill()
        }

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        callCardName.apply {
            setTextColor(Color.WHITE)
            textSize = 17f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        header.addView(callCardName)

        callTimer.apply {
            setTextColor(GRAY)
            textSize = 14f
            fontFeatureSettings = "tnum"
            setPadding(0, dpInt(2f), 0, 0)
        }
        header.addView(callTimer)
        card.addView(header)

        val buttons = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dpInt(54f)
            ).apply { topMargin = dpInt(14f) }
        }

        // Strict 1:1 squares. A weight would stretch the oval background.
        configureCallCircle(muteButton, dpInt(46f), "#2C2C2E", R.drawable.ic_ios_mic) {
            callback.onToggleMute()
        }
        configureCallCircle(speakerButton, dpInt(46f), "#2C2C2E", R.drawable.ic_ios_speaker) {
            callback.onToggleSpeaker()
        }
        configureCallCircle(hangUpButton, dpInt(46f), "#FF3B30", R.drawable.ic_ios_call_decline) {
            callback.onHangUp()
        }
        configureCallCircle(callAudioButton, dpInt(46f), "#2C2C2E", R.drawable.ic_ios_audio_output) {
            callback.onCallAudioOutput()
        }

        muteButton.layoutParams = LinearLayout.LayoutParams(dpInt(44f), dpInt(44f)).apply {
            rightMargin = dpInt(5f)
        }
        speakerButton.layoutParams = LinearLayout.LayoutParams(dpInt(44f), dpInt(44f)).apply {
            rightMargin = dpInt(5f)
        }
        callAudioButton.layoutParams = LinearLayout.LayoutParams(dpInt(44f), dpInt(44f)).apply {
            rightMargin = dpInt(5f)
        }
        hangUpButton.layoutParams = LinearLayout.LayoutParams(dpInt(44f), dpInt(44f)).apply {
            leftMargin = dpInt(5f)
        }
        buttons.addView(muteButton)
        buttons.addView(speakerButton)
        buttons.addView(callAudioButton)
        buttons.addView(hangUpButton)
        card.addView(buttons)
        return card
    }

    private fun buildQuickBar(): LinearLayout {
        val bar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dpInt(8f), dpInt(10f), dpInt(8f), dpInt(8f))
            layoutParams = fill()
        }

        for (index in 0 until 4) {
            val slot = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                isClickable = true
                isFocusable = true
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
                setOnClickListener {
                    if (index < quickAvatars.size && quickNames[index].text != "+") {
                        callback.onQuickContact(index)
                    } else {
                        callback.onAddQuickContact()
                    }
                }
            }

            val avatarFrame = FrameLayout(context)
            val avatar = AvatarView(context).apply {
                // Fixed 1:1 square so the circle can never turn into an oval.
                layoutParams = FrameLayout.LayoutParams(dpInt(48f), dpInt(48f), Gravity.CENTER)
                outlineProvider = object : ViewOutlineProvider() {
                    override fun getOutline(view: View, outline: Outline) {
                        outline.setOval(0, 0, view.width, view.height)
                    }
                }
                clipToOutline = true
            }
            avatarFrame.addView(avatar)
            val plus = TextView(context).apply {
                text = ""
                setTextColor(GRAY)
                textSize = 20f
                gravity = Gravity.CENTER
            }
            avatarFrame.addView(plus, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            ))
            avatarFrame.layoutParams = LinearLayout.LayoutParams(dpInt(48f), dpInt(48f)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
            }
            slot.addView(avatarFrame)

            val name = TextView(context).apply {
                text = "+"
                setTextColor(GRAY)
                textSize = 11f
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, dpInt(4f), 0, 0)
            }
            slot.addView(name)

            quickAvatars.add(avatar)
            quickNames.add(name)
            quickEmpty.add(plus)
            bar.addView(slot)
        }
        return bar
    }

    private fun buildTimerPill(): LinearLayout {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = fill()
        }
        row.addView(ImageView(context).apply {
            setImageResource(R.drawable.ic_ios_timer)
            layoutParams = LinearLayout.LayoutParams(dpInt(18f), dpInt(18f))
        })
        timerText.apply {
            text = "0:00"
            setTextColor(ORANGE)
            textSize = 15f
            fontFeatureSettings = "tnum"
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setPadding(dpInt(7f), 0, 0, 0)
        }
        row.addView(timerText)
        return row
    }

    private fun buildTimerCard(): LinearLayout {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dpInt(20f), dpInt(10f), dpInt(20f), dpInt(10f))
            layoutParams = fill()
        }

        configureCallCircle(timerPauseButton, dpInt(44f), "#3D2B10", R.drawable.ic_ios_pause) {
            callback.onTimerPause()
        }
        (timerPauseButton.getChildAt(0) as? ImageView)?.setColorFilter(ORANGE)
        card.addView(timerPauseButton)

        val cancel = FrameLayout(context)
        configureCallCircle(cancel, dpInt(44f), "#2C2C2E", R.drawable.ic_ios_x) {
            callback.onTimerCancel()
        }
        cancel.layoutParams = LinearLayout.LayoutParams(dpInt(44f), dpInt(44f)).apply {
            leftMargin = dpInt(10f)
        }
        card.addView(cancel)

        val right = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                leftMargin = dpInt(18f)
            }
        }
        right.addView(TextView(context).apply {
            text = "Timer"
            setTextColor(ORANGE)
            textSize = 12f
            gravity = Gravity.END
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        })
        timerBig.apply {
            text = "0:00"
            setTextColor(ORANGE)
            textSize = 34f
            fontFeatureSettings = "tnum"
            typeface = Typeface.create("sans-serif-thin", Typeface.NORMAL)
            gravity = Gravity.END
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        right.addView(timerBig)
        card.addView(right)
        return card
    }

    private fun buildMessageCountPill(): LinearLayout {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dpInt(14f), 0, dpInt(14f), 0)
            layoutParams = fill()
        }
        messageCountDot.layoutParams = LinearLayout.LayoutParams(dpInt(18f), dpInt(18f))
        messageCountDot.background = badgeDrawable(false)
        row.addView(messageCountDot)
        messageCountText.apply {
            setTextColor(Color.WHITE)
            textSize = 13f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            fontFeatureSettings = "tnum"
            setPadding(dpInt(8f), 0, 0, 0)
        }
        row.addView(messageCountText)
        return row
    }

    private fun buildRingerPill(): LinearLayout {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dpInt(14f), 0, dpInt(8f), 0)
            layoutParams = fill()
        }
        ringerIcon.apply {
            setImageResource(R.drawable.ic_ios_bell_off)
            layoutParams = LinearLayout.LayoutParams(dpInt(19f), dpInt(19f)).apply {
                rightMargin = dpInt(9f)
            }
        }
        row.addView(ringerIcon)
        val texts = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        ringerLabel.apply {
            setTextColor(GRAY)
            textSize = 10f
            maxLines = 1
        }
        ringerValue.apply {
            setTextColor(Color.WHITE)
            textSize = 15f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            maxLines = 1
        }
        texts.addView(ringerLabel)
        texts.addView(ringerValue)
        row.addView(texts)
        ringerBadge.apply {
            setTextColor(Color.WHITE)
            textSize = 12f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
            background = round(Color.parseColor("#2C2C2E"), dp(14f))
            setPadding(dpInt(12f), dpInt(7f), dpInt(12f), dpInt(7f))
            isClickable = true
            isFocusable = true
            setOnClickListener { callback.onRingerToggle() }
        }
        row.addView(ringerBadge)
        return row
    }

    private fun buildTorchPill(): LinearLayout {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
            setPadding(dpInt(20f), 0, dpInt(20f), 0)
            layoutParams = fill()
        }
        torchIcon.apply {
            setImageResource(R.drawable.ic_ios_flashlight)
            setColorFilter(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(dpInt(18f), dpInt(18f))
        }
        row.addView(torchIcon)
        row.addView(TextView(context).apply {
            text = "On"
            setTextColor(GRAY)
            textSize = 13f
            setPadding(dpInt(7f), 0, 0, 0)
        })
        return row
    }

    private fun buildTorchCard(): LinearLayout {
        TorchManager.prepare(context)
        torchMaxLevel = TorchManager.maxLevel()

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dpInt(18f), dpInt(10f), dpInt(14f), dpInt(10f))
            layoutParams = fill()
        }
        val top = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val icon = ImageView(context).apply {
            setImageResource(R.drawable.ic_ios_flashlight)
            setColorFilter(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(dpInt(28f), dpInt(28f)).apply {
                rightMargin = dpInt(14f)
            }
        }
        top.addView(icon)

        val texts = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        texts.addView(TextView(context).apply {
            text = "Flashlight"
            setTextColor(GRAY)
            textSize = 12f
        })
        texts.addView(TextView(context).apply {
            text = "On"
            setTextColor(Color.WHITE)
            textSize = 17f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        })
        top.addView(texts)

        top.addView(TextView(context).apply {
            text = "Turn Off"
            setTextColor(Color.WHITE)
            textSize = 13f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
            background = round(Color.parseColor("#2C2C2E"), dp(18f))
            setPadding(dpInt(16f), dpInt(9f), dpInt(16f), dpInt(9f))
            isClickable = true
            isFocusable = true
            setOnClickListener { callback.onTorchOff() }
        })
        card.addView(top)

        // The brightness bar only shows when the phone reports real levels.
        torchSliderBox.apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dpInt(30f)
            ).apply { topMargin = dpInt(4f) }
            visibility = if (torchMaxLevel > 1) View.VISIBLE else View.GONE
        }
        torchSlider.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dpInt(30f)
            )
            fraction = 1f
            onChanged = { value ->
                val level = (value * (torchMaxLevel - 1)).roundToInt() + 1
                callback.onTorchLevel(level)
            }
            onFinished = { value ->
                val level = (value * (torchMaxLevel - 1)).roundToInt() + 1
                callback.onTorchLevel(level)
            }
        }
        torchSliderBox.addView(torchSlider)
        card.addView(torchSliderBox)
        return card
    }

    private fun buildHotspotPill(): LinearLayout {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL or Gravity.END
            setPadding(dpInt(20f), 0, dpInt(20f), 0)
            layoutParams = fill()
        }
        hotspotIcon.apply {
            setImageResource(R.drawable.ic_ios_link)
            setColorFilter(GREEN)
            layoutParams = LinearLayout.LayoutParams(dpInt(22f), dpInt(22f))
        }
        row.addView(hotspotIcon)
        return row
    }

    private fun buildHotspotCard(): LinearLayout {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dpInt(20f), dpInt(10f), dpInt(14f), dpInt(10f))
            layoutParams = fill()
        }
        val icon = ImageView(context).apply {
            setImageResource(R.drawable.ic_ios_link)
            setColorFilter(GREEN)
            layoutParams = LinearLayout.LayoutParams(dpInt(26f), dpInt(26f)).apply {
                rightMargin = dpInt(14f)
            }
        }
        card.addView(icon)

        val texts = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        hotspotCardTitle.apply {
            text = "Personal Hotspot"
            setTextColor(Color.WHITE)
            textSize = 15f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            maxLines = 1
        }
        hotspotCardState.apply {
            text = "On"
            setTextColor(GREEN)
            textSize = 12f
            setPadding(0, dpInt(1f), 0, 0)
        }
        texts.addView(hotspotCardTitle)
        texts.addView(hotspotCardState)
        card.addView(texts)

        card.addView(TextView(context).apply {
            text = "Settings"
            setTextColor(Color.WHITE)
            textSize = 13f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
            background = round(Color.parseColor("#2C2C2E"), dp(17f))
            setPadding(dpInt(16f), dpInt(8f), dpInt(16f), dpInt(8f))
            isClickable = true
            isFocusable = true
            setOnClickListener { callback.onHotspotSettings() }
        })
        return card
    }

    private fun buildMapPill(): LinearLayout {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dpInt(14f), 0, dpInt(14f), 0)
            layoutParams = fill()
        }
        mapIcon.apply {
            setImageResource(R.drawable.ic_ios_nav_arrow)
            layoutParams = LinearLayout.LayoutParams(dpInt(19f), dpInt(19f)).apply {
                rightMargin = dpInt(9f)
            }
        }
        row.addView(mapIcon)
        mapDistancePill.apply {
            setTextColor(Color.WHITE)
            textSize = 14f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            fontFeatureSettings = "tnum"
            maxLines = 1
        }
        row.addView(mapDistancePill)
        return row
    }

    private fun buildMapCard(): LinearLayout {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dpInt(20f), dpInt(10f), dpInt(16f), dpInt(10f))
            layoutParams = fill()
            isClickable = true
            setOnClickListener { callback.onMapTap() }
        }

        val top = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        mapIconBig.apply {
            setImageResource(R.drawable.ic_ios_nav_arrow)
            layoutParams = LinearLayout.LayoutParams(dpInt(34f), dpInt(34f)).apply {
                rightMargin = dpInt(14f)
            }
        }
        top.addView(mapIconBig)

        val texts = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        mapDistanceText.apply {
            setTextColor(Color.WHITE)
            textSize = 22f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            fontFeatureSettings = "tnum"
            maxLines = 1
        }
        mapStreetText.apply {
            setTextColor(GRAY)
            textSize = 13f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        texts.addView(mapDistanceText)
        texts.addView(mapStreetText)
        top.addView(texts)

        mapEtaText.apply {
            setTextColor(GREEN)
            textSize = 13f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            fontFeatureSettings = "tnum"
            maxLines = 1
            setPadding(dpInt(8f), 0, 0, 0)
        }
        top.addView(mapEtaText)
        card.addView(top)

        mapActionsRow.apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dpInt(34f)
            ).apply { topMargin = dpInt(10f) }
            visibility = View.GONE
        }
        card.addView(mapActionsRow)
        return card
    }

    private fun buildLivePill(): LinearLayout {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dpInt(12f), 0, dpInt(12f), 0)
            layoutParams = fill()
        }
        livePillIcon.apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            layoutParams = LinearLayout.LayoutParams(dpInt(18f), dpInt(18f))
        }
        row.addView(livePillIcon)
        livePillValue.apply {
            setTextColor(Color.WHITE)
            textSize = 14f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            fontFeatureSettings = "tnum"
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dpInt(8f), 0, 0, 0)
        }
        row.addView(livePillValue)
        return row
    }

    private fun buildLiveCard(): LinearLayout {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dpInt(18f), dpInt(16f), dpInt(18f), dpInt(14f))
            layoutParams = fill()
            isClickable = true
            setOnClickListener { callback.onLiveTap() }
        }

        val top = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        liveCardIcon.apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            layoutParams = LinearLayout.LayoutParams(dpInt(32f), dpInt(32f)).apply {
                rightMargin = dpInt(12f)
            }
        }
        top.addView(liveCardIcon)

        val texts = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        liveLabel.apply {
            textSize = 11f
            setTextColor(GRAY)
            letterSpacing = 0.06f
            maxLines = 1
        }
        liveTitle.apply {
            setTextColor(Color.WHITE)
            textSize = 17f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dpInt(2f), 0, 0)
        }
        liveSubtitle.apply {
            setTextColor(GRAY)
            textSize = 12f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dpInt(2f), 0, 0)
        }
        texts.addView(liveLabel)
        texts.addView(liveTitle)
        texts.addView(liveSubtitle)
        top.addView(texts)

        liveCardValue.apply {
            textSize = 17f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            fontFeatureSettings = "tnum"
            maxLines = 1
            setPadding(dpInt(8f), 0, 0, 0)
        }
        top.addView(liveCardValue)
        card.addView(top)

        liveBarFill.background = round(Color.WHITE, dp(2f))
        liveBarRest.background = round(Color.parseColor("#2C2C2E"), dp(2f))
        liveBarTrack.apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dpInt(4f)
            ).apply { topMargin = dpInt(12f) }
            addView(liveBarFill, LinearLayout.LayoutParams(0, dpInt(4f), 1f))
            addView(liveBarRest, LinearLayout.LayoutParams(0, dpInt(4f), 0f))
            visibility = View.GONE
        }
        card.addView(liveBarTrack)

        liveActionsRow.apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dpInt(34f)
            ).apply { topMargin = dpInt(12f) }
            visibility = View.GONE
        }
        card.addView(liveActionsRow)
        return card
    }

    private fun buildStandbyPill(): LinearLayout {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dpInt(14f), 0, dpInt(14f), 0)
            layoutParams = fill()
        }
        // Two dots, one on each side: the camera hole hides the middle.
        row.addView(View(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.WHITE)
            }
            alpha = 0.8f
            layoutParams = LinearLayout.LayoutParams(dpInt(6f), dpInt(6f))
        })
        row.addView(View(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, dpInt(1f), 1f)
        })
        row.addView(View(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.WHITE)
            }
            alpha = 0.8f
            layoutParams = LinearLayout.LayoutParams(dpInt(6f), dpInt(6f))
        })
        return row
    }

    private fun buildPrivacyDots() {
        privacyBox.apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                dpInt(22f), dpInt(8f),
                Gravity.TOP or Gravity.END
            ).apply {
                topMargin = dpInt(7f)
                rightMargin = dpInt(8f)
            }
            visibility = View.GONE
        }
        cameraDot.apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#30D158"))
            }
            layoutParams = LinearLayout.LayoutParams(dpInt(5f), dpInt(5f)).apply {
                rightMargin = dpInt(3f)
            }
            visibility = View.GONE
        }
        micDot.apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#FF9F0A"))
            }
            layoutParams = LinearLayout.LayoutParams(dpInt(5f), dpInt(5f))
            visibility = View.GONE
        }
        privacyBox.addView(cameraDot)
        privacyBox.addView(micDot)
    }

    private fun capsule(text: String, bg: Int, fg: Int, onClick: () -> Unit): TextView {
        return TextView(context).apply {
            this.text = text
            setTextColor(fg)
            textSize = 13f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
            background = round(bg, dp(17f))
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dpInt(10f), 0, dpInt(10f), 0)
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }
    }

    private fun configureCapsule(button: TextView, color: String, textColor: Int) {
        button.apply {
            gravity = Gravity.CENTER
            textSize = 14f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(textColor)
            background = round(Color.parseColor(color), dp(16f))
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                rightMargin = dpInt(8f)
            }
        }
    }

    private fun buildGlimpseCard(): LinearLayout {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dpInt(18f), dpInt(10f), dpInt(14f), dpInt(10f))
            layoutParams = fill()
        }
        glimpseIcon.apply {
            layoutParams = LinearLayout.LayoutParams(dpInt(24f), dpInt(24f)).apply {
                rightMargin = dpInt(12f)
            }
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        card.addView(glimpseIcon)

        val texts = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        glimpseTitle.apply {
            setTextColor(Color.WHITE)
            textSize = 17f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        glimpseSubtitle.apply {
            setTextColor(GRAY)
            textSize = 14f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dpInt(2f), 0, 0)
        }
        texts.addView(glimpseTitle)
        texts.addView(glimpseSubtitle)
        card.addView(texts)

        glimpseAction.apply {
            setTextColor(Color.WHITE)
            textSize = 13f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
            background = round(Color.parseColor("#3A3A3C"), dp(14f))
            setPadding(dpInt(12f), dpInt(7f), dpInt(12f), dpInt(7f))
            isClickable = true
            isFocusable = true
            visibility = View.GONE
            setOnClickListener { callback.onGlimpseAction() }
        }
        card.addView(glimpseAction)
        return card
    }

    private fun buildBubble() {
        val size = dpInt(40f)
        bubbleRoot.setPadding(dpInt(5f), dpInt(5f), dpInt(5f), dpInt(5f))
        bubbleCircle.apply {
            background = round(Color.BLACK, dp(20f))
            elevation = dp(6f)
            isClickable = true
            isFocusable = true
            setOnClickListener { callback.onSwapLayers() }
        }
        bubbleAvatar.layoutParams = FrameLayout.LayoutParams(dpInt(34f), dpInt(34f), Gravity.CENTER)
        bubbleGlyph.apply {
            setTextColor(Color.WHITE)
            textSize = 19f
            gravity = Gravity.CENTER
            layoutParams = FrameLayout.LayoutParams(size, size, Gravity.CENTER)
        }
        bubbleIcon.apply {
            setColorFilter(Color.WHITE)
            scaleType = ImageView.ScaleType.FIT_CENTER
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(dpInt(21f), dpInt(21f), Gravity.CENTER)
        }
        bubbleCircle.addView(bubbleAvatar)
        bubbleCircle.addView(bubbleGlyph)
        bubbleCircle.addView(bubbleIcon)
        bubbleRoot.addView(bubbleCircle, FrameLayout.LayoutParams(size, size, Gravity.CENTER))
    }

    // ------------------------------------------------------------ public api

    fun setSecondary(data: BubbleData?) {
        bubbleData = data
        updateBubble()
    }

    /** Re-lays out the window after a rotation or a cutout change. */
    fun onScreenChanged() {
        if (!attached) return
        refreshDisplay()
        if (ducked) layoutWindow(final = true)
        else render(currentState, currentKind, animate = false)
    }

    fun setDucked(value: Boolean) {
        if (ducked == value) return
        ducked = value
        if (value) {
            content.animate().alpha(0f).setDuration(180).start()
            hideBubble()
        } else {
            render(currentState, currentKind, animate = false)
        }
        applyWindowFlags()
    }

    fun setTimerText(millis: Long) {
        val text = formatClock(millis / 1000)
        timerText.text = text
        timerBig.text = text
    }

    fun setGlimpse(icon: String, title: String, subtitle: String, action: String?) {
        val drawable = glyphIcon(icon)
        if (drawable != null) {
            glimpseIcon.setImageResource(drawable)
            glimpseIcon.visibility = View.VISIBLE
        } else {
            glimpseIcon.visibility = View.GONE
        }
        glimpseTitle.text = title
        glimpseSubtitle.text = subtitle
        if (action == null) {
            glimpseAction.visibility = View.GONE
        } else {
            glimpseAction.visibility = View.VISIBLE
            glimpseAction.text = action
        }
    }

    fun setMedia(title: String, artist: String, art: Bitmap?, playing: Boolean) {
        titleView.text = title.ifBlank { "Nothing playing" }
        artistView.text = artist.ifBlank { "Media" }
        waveSmall.playing = playing
        waveBig.playing = playing
        playButton.setImageResource(if (playing) R.drawable.ic_ios_pause else R.drawable.ic_ios_play)
        // The small pill shows the Spotify logo. The big card keeps the art.
        if (MediaManager.packageName.contains("spotify", ignoreCase = true)) {
            artSmall.setImageResource(R.drawable.ic_spotify_logo)
        } else {
            setArt(artSmall, art)
        }
        setArt(artBig, art)
    }

    fun setPlaying(playing: Boolean) {
        waveSmall.playing = playing
        waveBig.playing = playing
        playButton.setImageResource(if (playing) R.drawable.ic_ios_pause else R.drawable.ic_ios_play)
    }

    fun setFavorite(on: Boolean) {
        favorite = on
        favoriteButton.setImageResource(
            if (on) R.drawable.ic_ios_heart_filled else R.drawable.ic_ios_heart_outline
        )
        if (on) favoriteButton.clearColorFilter() else favoriteButton.setColorFilter(Color.WHITE)
    }

    fun setProgress(positionMs: Long, durationMs: Long) {
        if (seekBar.dragging) return
        val total = durationMs.coerceAtLeast(0L)
        seekBar.fraction = if (total > 0L) (positionMs.toFloat() / total) else 0f
        elapsedView.text = formatClock(positionMs / 1000)
        totalView.text = formatClock(total / 1000)
    }

    fun setCharging(percent: Int) {
        chargePercent.text = "${percent.coerceIn(0, 100)}%"
    }

    fun setBluetooth(name: String, level: Int) {
        val safeName = name.ifBlank { "Bluetooth device" }
        bluetoothName.text = safeName
        val nothingStyle = listOf("nothing", "cmf", "buds").any {
            safeName.lowercase().contains(it)
        }
        buds.dotMatrix = nothingStyle
        bluetoothName.typeface = if (nothingStyle) Typeface.MONOSPACE
        else Typeface.create("sans-serif-medium", Typeface.NORMAL)
        bluetoothName.letterSpacing = if (nothingStyle) 0.12f else 0f
        if (level in 0..100) {
            bluetoothRing.visibility = View.VISIBLE
            bluetoothRing.progress = level / 100f
            bluetoothPercent.visibility = View.VISIBLE
            bluetoothPercent.text = "$level%"
            bluetoothPercent.setTextColor(if (nothingStyle) Color.WHITE else GRAY)
        } else {
            bluetoothRing.visibility = View.GONE
            bluetoothPercent.visibility = View.GONE
        }
    }

    fun setMessage(
        app: String,
        sender: String,
        lines: List<String>,
        avatar: Bitmap?,
        canReply: Boolean,
        count: Int = 0
    ) {
        val whatsapp = app == MessageManager.APP_WHATSAPP
        val label = if (whatsapp) "WhatsApp" else "Instagram"
        val body = lines.ifEmpty { listOf("") }
        messageSender.text = sender
        messagePreview.text = body.lastOrNull().orEmpty()
        messageCardName.text = sender
        messageCardHeader.text = "$label • now"
        messageCardDot.background = badgeDrawable(whatsapp)
        messageAvatar.setAvatar(avatar)
        messageCardAvatar.setAvatar(avatar)
        messageBadge.background = badgeDrawable(whatsapp)
        messageCountDot.background = badgeDrawable(whatsapp)
        messageCountText.text = count.coerceAtLeast(1).toString()

        val shown = body.takeLast(messageLines.size)
        for ((index, line) in messageLines.withIndex()) {
            val text = shown.getOrNull(index)
            line.text = text.orEmpty()
            line.visibility = if (text.isNullOrBlank()) View.GONE else View.VISIBLE
        }
        messageReplyRow.visibility = if (canReply) View.VISIBLE else View.GONE
        replyInput.setText("")
        setKeyboardFocus(false)
    }

    fun setUnread(app: String, count: Int) {
        val whatsapp = app == MessageManager.APP_WHATSAPP
        messageCountDot.background = badgeDrawable(whatsapp)
        messageCountText.text = count.coerceAtLeast(1).toString()
    }

    fun setCall(caller: String, source: String, avatar: Bitmap?, incoming: Boolean) {
        val name = caller.ifBlank { "Call" }
        callName.text = name
        callCardName.text = name
        callSource.text = source.ifBlank { "mobile" }
        callAvatar.setAvatar(avatar)
        callSubtitle.text = if (incoming) "Incoming Call" else "On Call"
        if (incoming) startPulse()
    }

    fun setRinger(mode: Int) {
        val silent = mode == 0
        ringerLabel.text = if (silent) "Silent" else "Vibrate"
        ringerValue.text = "On"
        ringerBadge.text = if (silent) "Unmute" else "Mute"
        ringerIcon.setImageResource(R.drawable.ic_ios_bell_off)
    }

    fun setHotspot(on: Boolean) {
        hotspotCardState.text = if (on) "On" else "Off"
        hotspotCardState.setTextColor(if (on) GREEN else GRAY)
    }

    fun setTorch(on: Boolean) {
        torchIcon.visibility = if (on) View.VISIBLE else View.GONE
    }

    fun setMap(distance: String, street: String, eta: String) {
        mapDistancePill.text = distance.ifBlank { "--" }
        mapDistanceText.text = distance.ifBlank { "--" }
        mapStreetText.text = street
        mapEtaText.text = eta
        mapEtaText.visibility = if (eta.isBlank()) View.GONE else View.VISIBLE
    }

    /** The real notification actions of the Maps card. */
    fun setMapActions(actions: List<String>) {
        mapActionCount = actions.size
        mapActionsRow.removeAllViews()
        if (actions.isEmpty()) {
            mapActionsRow.visibility = View.GONE
            return
        }
        mapActionsRow.visibility = View.VISIBLE
        val labels = actions.take(3)
        labels.forEachIndexed { index, label ->
            val button = capsule(label, Color.parseColor("#2C2C2E"), Color.WHITE) {
                callback.onMapAction(index)
            }
            mapActionsRow.addView(button, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                rightMargin = if (index < labels.size - 1) dpInt(8f) else 0
            })
        }
    }

    /** Fills the one shared live activity card and pill. */
    fun setLive(card: LiveCard?) {
        if (card == null) {
            liveData = null
            return
        }
        liveData = card
        if (card.icon != null) {
            livePillIcon.clearColorFilter()
            livePillIcon.setImageBitmap(card.icon)
            liveCardIcon.clearColorFilter()
            liveCardIcon.setImageBitmap(card.icon)
        } else if (card.iconRes != 0) {
            livePillIcon.setImageResource(card.iconRes)
            livePillIcon.setColorFilter(card.accent)
            liveCardIcon.setImageResource(card.iconRes)
            liveCardIcon.setColorFilter(card.accent)
        }
        livePillValue.text = card.value
        livePillValue.setTextColor(card.accent)
        liveLabel.text = card.label
        liveLabel.setTextColor(card.accent)
        liveTitle.text = card.title
        liveSubtitle.text = card.subtitle
        liveSubtitle.visibility = if (card.subtitle.isBlank()) View.GONE else View.VISIBLE
        liveCardValue.text = card.value
        liveCardValue.setTextColor(card.accent)
        setLiveProgress(card.progress, card.accent)
        liveHasActions = card.actions.isNotEmpty()
        liveActionsRow.removeAllViews()
        if (!liveHasActions) {
            liveActionsRow.visibility = View.GONE
            return
        }
        liveActionsRow.visibility = View.VISIBLE
        val shown = card.actions.take(3)
        shown.forEachIndexed { index, action ->
            val button = capsule(
                action.label,
                if (action.filled) action.color else Color.parseColor("#2C2C2E"),
                if (action.filled) Color.BLACK else action.color
            ) { callback.onLiveAction(index) }
            liveActionsRow.addView(button, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                rightMargin = if (index < shown.size - 1) dpInt(8f) else 0
            })
        }
    }

    /** Camera and microphone dots, drawn over every island shape. */
    fun setPrivacy(camera: Boolean, mic: Boolean) {
        cameraDot.visibility = if (camera) View.VISIBLE else View.GONE
        micDot.visibility = if (mic) View.VISIBLE else View.GONE
        privacyBox.visibility = if (camera || mic) View.VISIBLE else View.GONE
    }

    private fun setLiveProgress(progress: Float, accent: Int) {
        liveHasProgress = progress > -1.5f
        if (!liveHasProgress) {
            liveBarTrack.visibility = View.GONE
            livePulse?.cancel()
            livePulse = null
            liveBarTrack.alpha = 1f
            return
        }
        liveBarTrack.visibility = View.VISIBLE
        liveBarFill.background = round(accent, dp(2f))
        if (progress < 0f) {
            liveBarFill.layoutParams = LinearLayout.LayoutParams(0, dpInt(4f), 0.45f)
            liveBarRest.layoutParams = LinearLayout.LayoutParams(0, dpInt(4f), 0.55f)
            if (livePulse == null) {
                livePulse = android.animation.ObjectAnimator.ofFloat(
                    liveBarTrack, "alpha", 1f, 0.45f
                ).apply {
                    duration = 700
                    repeatCount = android.animation.ValueAnimator.INFINITE
                    repeatMode = android.animation.ValueAnimator.REVERSE
                }
                livePulse?.start()
            }
        } else {
            livePulse?.cancel()
            livePulse = null
            liveBarTrack.alpha = 1f
            val fraction = progress.coerceIn(0f, 1f)
            liveBarFill.layoutParams = LinearLayout.LayoutParams(
                0, dpInt(4f), fraction.coerceAtLeast(0.0001f)
            )
            liveBarRest.layoutParams = LinearLayout.LayoutParams(
                0, dpInt(4f), (1f - fraction).coerceAtLeast(0.0001f)
            )
        }
        liveBarTrack.requestLayout()
    }

    fun setCallDuration(seconds: Long) {
        val text = formatClock(seconds)
        callTimerSmall.text = text
        callTimer.text = text
    }

    fun setCallControls(muted: Boolean, speaker: Boolean) {
        tintCircle(muteButton, muted)
        tintCircle(speakerButton, speaker)
    }

    private fun tintCircle(frame: FrameLayout, active: Boolean) {
        frame.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(if (active) Color.WHITE else Color.parseColor("#2C2C2E"))
        }
        val icon = frame.getChildAt(0) as? ImageView ?: return
        icon.setColorFilter(if (active) Color.BLACK else Color.WHITE)
    }

    fun setQuickContacts(list: List<QuickContact>) {
        for (index in 0 until 4) {
            val contact = list.getOrNull(index)
            quickAvatars[index].setAvatar(contact?.avatar)
            quickNames[index].text = contact?.name ?: "+"
            quickNames[index].setTextColor(
                if (contact == null) GRAY else Color.parseColor("#F2F2F7")
            )
            quickEmpty[index].text = if (contact == null) "+" else ""
            quickEmpty[index].textSize = 20f
        }
    }

    fun updateCalibration() {
        render(currentState, currentKind, animate = false)
    }

    fun closeKeyboard() = setKeyboardFocus(false)

    // ---------------------------------------------------------------- window

    fun show() {
        if (attached) return
        try {
            applySize()
            windowManager.addView(root, params)
            attached = true
            layoutWindow(final = true)
            applyWindowFlags()
        } catch (e: Exception) {
            attached = false
            Log.w(tag, "Overlay add failed: ${e.message}")
        }
    }

    fun hide() {
        stopProgress()
        ticker.removeCallbacks(settleLayout)
        hideBubble()
        if (!attached) return
        try {
            windowManager.removeView(root)
        } catch (e: Exception) {
            Log.w(tag, "Overlay remove failed: ${e.message}")
        }
        attached = false
    }

    /** Slide the message popup down from above, like the iOS banner. */
    private fun dropMessageIn() {
        pill.animate().cancel()
        pill.translationY = -dp(12f)
        pill.animate().translationY(0f).setDuration(300)
            .setInterpolator(android.view.animation.OvershootInterpolator(1.15f)).start()
    }

    /** Slide the message popup back up before it closes. */
    fun slideMessageUp() {
        if (currentState != IslandState.MESSAGE) return
        pill.animate().cancel()
        pill.animate().translationY(-dp(16f)).setDuration(200)
            .setInterpolator(DecelerateInterpolator()).start()
    }

    /** Only the inner pill changes here. The window itself stays put. */
    private fun applySize() {
        pill.layoutParams = FrameLayout.LayoutParams(
            currentWidth.roundToInt().coerceAtLeast(1),
            currentHeight.roundToInt().coerceAtLeast(1),
            Gravity.TOP or Gravity.CENTER_HORIZONTAL
        )
        pill.pivotX = currentWidth / 2f
        pill.pivotY = 0f
        background.cornerRadius = currentRadius
        pill.invalidateOutline()
        pill.requestLayout()
    }

    /**
     * Sizes and places the overlay window. It is called once per state change,
     * never from the spring animation frames, so SystemUI is not disturbed.
     * While a state animates the window keeps the larger of the two sizes.
     */
    private fun layoutWindow(final: Boolean = false) {
        if (!attached) return
        refreshDisplay()
        val target = targetSize(currentState)
        val width = if (final) target[0] else maxOf(target[0], currentWidth)
        val height = if (final) target[1] else maxOf(target[1], currentHeight)
        val screenWidth = metrics.widthPixels.toFloat()
        val screenHeight = metrics.heightPixels.toFloat()
        // Keep the side bubble clear of the status bar icons on the right.
        val safeRight = screenWidth - dp(78f)
        val bubbleWidth = dp(BUBBLE_SIZE_DP + 12f)
        val windowW = (width + pad * 2f).roundToInt()
        val windowH = (height + pad * 2f).roundToInt()
        params.width = windowW
        params.height = windowH
        groupShift = if (bubbleAttached && !isCard(currentState)) {
            ((screenWidth - target[0]) / 2f + prefs.xOffset * metrics.density +
                target[0] + bubbleWidth - safeRight).coerceAtLeast(0f)
        } else {
            0f
        }
        val cut = cutoutBounds
        val leftCut = cut != null && cut.left <= 0 && cut.right < screenWidth / 2f
        val rightCut = cut != null && cut.right >= screenWidth && cut.left > screenWidth / 2f
        bubbleOnLeft = false
        if (cut != null && (leftCut || rightCut)) {
            // Landscape: sit beside the camera cutout, centred on it.
            val gap = dp(6f)
            params.gravity = Gravity.TOP or Gravity.LEFT
            if (leftCut) {
                params.x = (cut.right + gap - pad).roundToInt()
                lastPillLeft = cut.right + gap
            } else {
                params.x = (cut.left - gap - windowW + pad).roundToInt()
                lastPillLeft = cut.left - gap - width
                bubbleOnLeft = true
            }
            val windowY = cut.exactCenterY() - windowH / 2f
            params.y = windowY.roundToInt().coerceIn(
                0, maxOf(0, (screenHeight - windowH).roundToInt())
            )
            lastPillTop = params.y + pad
            groupShift = 0f
        } else {
            // Portrait and any top cutout: top centre, like the punch hole.
            params.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            params.x = (prefs.xOffset * metrics.density - groupShift).roundToInt()
            params.y = (prefs.yOffset * metrics.density - pad).roundToInt()
            lastPillLeft = (screenWidth - width) / 2f +
                prefs.xOffset * metrics.density - groupShift
            lastPillTop = prefs.yOffset * metrics.density
        }
        try {
            windowManager.updateViewLayout(root, params)
        } catch (e: Exception) {
            Log.w(tag, "Window update failed: ${e.message}")
        }
        layoutBubble()
    }

    /** The island steps aside while the shade or Quick Settings is open. */
    fun setShadeOpen(open: Boolean) {
        if (shadeOpen == open) return
        shadeOpen = open
        if (open) hideBubble()
        root.visibility = if (open) View.GONE else View.VISIBLE
        applyWindowFlags()
        if (!open) layoutWindow(final = true)
    }

    /** Touch and focus flags follow the current state. */
    private fun applyWindowFlags() {
        var flags = params.flags
        val interactive = !shadeOpen && !ducked && currentState != IslandState.HIDDEN
        flags = if (interactive) {
            flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        } else {
            flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        }
        val outside = interactive && isCard(currentState)
        flags = if (outside) {
            flags or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        } else {
            flags and WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH.inv()
        }
        flags = if (keyboardOpen) {
            flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
        } else {
            flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        }
        if (flags == params.flags) return
        params.flags = flags
        if (!attached) return
        try {
            windowManager.updateViewLayout(root, params)
        } catch (e: Exception) {
            Log.w(tag, "Flag update failed: ${e.message}")
        }
    }

    // ---------------------------------------------------------------- states

    fun render(state: IslandState, kind: String?, animate: Boolean = true) {
        lastStateChange = SystemClock.uptimeMillis()
        val previous = currentState
        currentState = state
        currentKind = kind
        if (ducked) return

        val visibility = arrayOf<Pair<View, Boolean>>(
            compactRow to (state == IslandState.COMPACT),
            mediaCard to (state == IslandState.EXPANDED),
            chargingCard to (state == IslandState.POPIN && kind == KIND_CHARGING),
            bluetoothCard to (state == IslandState.POPIN && kind == KIND_BLUETOOTH),
            messagePill to (state == IslandState.MESSAGE),
            messageCountPill to (state == IslandState.MESSAGE_COUNT),
            messageCard to (state == IslandState.MESSAGE_EXPANDED),
            callIncomingCard to (state == IslandState.CALL_INCOMING),
            callCompactRow to (state == IslandState.CALL_ONGOING),
            callCard to (state == IslandState.CALL_ONGOING_EXPANDED),
            quickBar to (state == IslandState.QUICK_CALL),
            timerPill to (state == IslandState.TIMER),
            timerCard to (state == IslandState.TIMER_EXPANDED),
            ringerPill to (state == IslandState.RINGER),
            torchPill to (state == IslandState.TORCH),
            torchCard to (state == IslandState.TORCH_EXPANDED),
            hotspotPill to (state == IslandState.HOTSPOT),
            hotspotCard to (state == IslandState.HOTSPOT_EXPANDED),
            mapPill to (state == IslandState.MAP),
            mapCard to (state == IslandState.MAP_EXPANDED),
            glimpseCard to (state == IslandState.POPIN && kind == KIND_GLIMPSE),
            livePill to isLiveCompact(state),
            liveCard to isLiveCard(state),
            standbyPill to (state == IslandState.STANDBY)
        )
        // On a collapse the old card stays visible for its 100 ms fade out.
        // The new compact views come in with the fade back near the end.
        if (animate && isShrinking(state)) {
            pendingVisibility = visibility
        } else {
            pendingVisibility = null
            showOnly(*visibility)
        }

        val card = isCard(state)
        // The standby pill keeps a hairline so it never hides on a black bar.
        val outline = card || state == IslandState.STANDBY
        background.setStroke(if (outline) dpInt(1f) else 0, HAIRLINE)
        pill.elevation = if (card) dp(10f) else 0f

        if (state == IslandState.MESSAGE) {
            if (previous != IslandState.MESSAGE) dropMessageIn()
        } else {
            pill.animate().cancel()
            pill.translationY = 0f
        }

        if (state != IslandState.CALL_INCOMING) stopPulse()
        if (state != IslandState.MESSAGE_EXPANDED) setKeyboardFocus(false)
        if (state == IslandState.EXPANDED) startProgress() else stopProgress()
        if (state == IslandState.EXPANDED) {
            setProgress(MediaManager.positionNow(), MediaManager.durationMs)
            setFavorite(MediaManager.favorite)
            setMedia(MediaManager.title, MediaManager.artist, MediaManager.art, MediaManager.playing)
        }
        updateBubble()

        val target = targetSize(state)
        if (animate) {
            val growing = target[0] > currentWidth + 1f || target[1] > currentHeight + 1f
            // A pending collapse resize must never fight a new expand.
            ticker.removeCallbacks(settleLayout)
            ticker.removeCallbacks(fadeContentBack)
            resetHorizontalSwipe()
            if (growing) {
                // Expand: the centred window takes the big size first, then the
                // inner pill springs out inside it.
                layoutWindow(final = false)
                animateContentIn(state == IslandState.HIDDEN)
            } else {
                // Collapse: the window keeps its width while the pill springs
                // back. The end listener shrinks the window afterwards.
                fadeContentOut()
            }
            animateTo(widthProperty, "width", target[0], settlesWindow = true)
            animateTo(heightProperty, "height", target[1], settlesWindow = true)
            animateTo(radiusProperty, "radius", target[2])
            animateTo(scaleProperty, "scale", if (state == IslandState.HIDDEN) 0.92f else 1f)
            // Safety net: if a spring never ends, settle the window later.
            ticker.postDelayed(settleLayout, 900L)
        } else {
            cancelSprings()
            content.animate().cancel()
            content.alpha = if (state == IslandState.HIDDEN) 0f else 1f
            content.scaleX = 1f
            content.scaleY = 1f
            currentWidth = target[0]
            currentHeight = target[1]
            currentRadius = target[2]
            pill.scaleX = if (state == IslandState.HIDDEN) 0.92f else 1f
            pill.scaleY = pill.scaleX
            applySize()
        }

        applyWindowFlags()
        // One window resize per state change. The pill moves inside the window.
        if (!animate) {
            ticker.removeCallbacks(settleLayout)
            ticker.removeCallbacks(fadeContentBack)
            layoutWindow(final = true)
        }
    }

    /** True when this state shows the hairline border and the shadow. */
    private fun isCard(state: IslandState): Boolean = when (state) {
        IslandState.HIDDEN, IslandState.COMPACT, IslandState.MESSAGE,
        IslandState.MESSAGE_COUNT, IslandState.TIMER, IslandState.CALL_ONGOING,
        IslandState.RINGER, IslandState.TORCH, IslandState.HOTSPOT,
        IslandState.MAP, IslandState.STANDBY, IslandState.SHAZAM,
        IslandState.RIDE, IslandState.WORKOUT, IslandState.SCORE,
        IslandState.FILE, IslandState.SCREENREC, IslandState.STOPWATCH,
        IslandState.PINNED -> false
        else -> true
    }

    /** Small live pill states: icon plus one value. */
    private fun isLiveCompact(state: IslandState): Boolean = when (state) {
        IslandState.SHAZAM, IslandState.RIDE, IslandState.WORKOUT,
        IslandState.SCORE, IslandState.FILE, IslandState.SCREENREC,
        IslandState.STOPWATCH, IslandState.PINNED -> true
        else -> false
    }

    /** Expanded live card states. */
    private fun isLiveCard(state: IslandState): Boolean = when (state) {
        IslandState.SHAZAM_EXPANDED, IslandState.RIDE_EXPANDED,
        IslandState.WORKOUT_EXPANDED, IslandState.SCORE_EXPANDED,
        IslandState.FILE_EXPANDED, IslandState.SCREENREC_EXPANDED,
        IslandState.STOPWATCH_EXPANDED, IslandState.PINNED_EXPANDED,
        IslandState.ALARM, IslandState.ALARM_EXPANDED -> true
        else -> false
    }

    private fun liveCardHeight(): Float = when {
        liveHasActions -> 150f
        liveHasProgress -> 128f
        else -> 112f
    }

    private fun showOnly(vararg entries: Pair<View, Boolean>) {
        for ((view, visible) in entries) view.visibility = if (visible) View.VISIBLE else View.GONE
    }

    private fun collapseCurrent() {
        // Closing must never keep a sideways slide from a swipe.
        resetHorizontalSwipe()
        when (currentState) {
            IslandState.MESSAGE, IslandState.MESSAGE_EXPANDED -> callback.onMessageDismiss()
            IslandState.CALL_INCOMING -> callback.onCallCollapse()
            IslandState.CALL_ONGOING_EXPANDED -> callback.onCallCollapse()
            IslandState.CALL_ONGOING -> callback.onCallCollapse()
            IslandState.TIMER_EXPANDED -> callback.onCollapse()
            IslandState.TORCH_EXPANDED -> callback.onCollapse()
            IslandState.HOTSPOT_EXPANDED -> callback.onCollapse()
            IslandState.MAP_EXPANDED -> callback.onCollapse()
            IslandState.STANDBY -> callback.onStandbyRestore()
            IslandState.SHAZAM_EXPANDED, IslandState.RIDE_EXPANDED,
            IslandState.WORKOUT_EXPANDED, IslandState.SCORE_EXPANDED,
            IslandState.FILE_EXPANDED, IslandState.SCREENREC_EXPANDED,
            IslandState.STOPWATCH_EXPANDED, IslandState.PINNED_EXPANDED,
            IslandState.ALARM_EXPANDED -> callback.onLiveCollapse()
            else -> callback.onCollapse()
        }
    }

    private fun targetSize(state: IslandState): FloatArray {
        val full = min(metrics.widthPixels - dp(32f), dp(430f))
        val narrow = min(metrics.widthPixels - dp(112f), dp(360f))
        return when (state) {
            IslandState.HIDDEN -> floatArrayOf(dp(26f), dp(18f), dp(9f))
            IslandState.COMPACT -> {
                val w = dp(prefs.compactWidth.toFloat()).coerceIn(dp(70f), dp(240f))
                val h = dp(prefs.compactHeight.toFloat()).coerceIn(dp(28f), dp(70f))
                floatArrayOf(min(w, full), h, h / 2f)
            }
            IslandState.EXPANDED -> floatArrayOf(full, dp(196f), dp(42f))
            IslandState.POPIN -> floatArrayOf(narrow, dp(92f), dp(42f))
            IslandState.MESSAGE -> floatArrayOf(narrow, dp(72f), dp(32f))
            IslandState.MESSAGE_COUNT -> floatArrayOf(dp(150f), dp(44f), dp(22f))
            IslandState.MESSAGE_EXPANDED -> floatArrayOf(narrow, dp(268f), dp(38f))
            IslandState.TIMER -> floatArrayOf(dp(152f), dp(38f), dp(19f))
            IslandState.TIMER_EXPANDED -> floatArrayOf(min(dp(340f), full), dp(88f), dp(44f))
            IslandState.RINGER -> floatArrayOf(min(dp(196f), narrow), dp(46f), dp(23f))
            IslandState.TORCH -> floatArrayOf(dp(138f), dp(40f), dp(20f))
            IslandState.TORCH_EXPANDED -> floatArrayOf(
                min(dp(310f), narrow),
                dp(if (torchSliderBox.visibility == View.VISIBLE) 116f else 82f),
                dp(41f)
            )
            IslandState.HOTSPOT -> floatArrayOf(dp(120f), dp(40f), dp(20f))
            IslandState.HOTSPOT_EXPANDED -> floatArrayOf(min(dp(330f), full), dp(82f), dp(41f))
            IslandState.MAP -> floatArrayOf(dp(190f), dp(40f), dp(20f))
            IslandState.MAP_EXPANDED -> floatArrayOf(
                narrow,
                dp(if (mapActionCount > 0) 150f else 112f),
                dp(42f)
            )
            IslandState.STANDBY -> floatArrayOf(dp(86f), dp(26f), dp(13f))
            IslandState.SHAZAM, IslandState.RIDE, IslandState.WORKOUT,
            IslandState.SCORE, IslandState.FILE, IslandState.SCREENREC,
            IslandState.STOPWATCH, IslandState.PINNED ->
                floatArrayOf(min(dp(182f), narrow), dp(40f), dp(20f))
            IslandState.SHAZAM_EXPANDED, IslandState.RIDE_EXPANDED,
            IslandState.WORKOUT_EXPANDED, IslandState.SCORE_EXPANDED,
            IslandState.FILE_EXPANDED, IslandState.SCREENREC_EXPANDED,
            IslandState.STOPWATCH_EXPANDED, IslandState.PINNED_EXPANDED,
            IslandState.ALARM, IslandState.ALARM_EXPANDED ->
                floatArrayOf(narrow, dp(liveCardHeight()), dp(34f))
            IslandState.CALL_ONGOING -> floatArrayOf(dp(148f), dp(40f), dp(20f))
            IslandState.CALL_ONGOING_EXPANDED -> floatArrayOf(narrow, dp(150f), dp(42f))
            IslandState.CALL_INCOMING -> floatArrayOf(full, dp(74f), dp(37f))
            IslandState.QUICK_CALL -> floatArrayOf(narrow, dp(116f), dp(36f))
        }
    }

    private fun animateTo(
        property: FloatPropertyCompat<View>,
        key: String,
        target: Float,
        settlesWindow: Boolean = false
    ) {
        try {
            springs.remove(key)?.cancel()
            val animation = SpringAnimation(pill, property)
            animation.spring = SpringForce(target).apply {
                stiffness = 380f
                dampingRatio = 0.76f
            }
            if (settlesWindow) {
                // Shrink the window only when the pill has fully settled.
                animation.addEndListener { _, canceled, _, _ ->
                    if (!canceled) maybeSettleWindow()
                }
            }
            animation.start()
            springs[key] = animation
        } catch (e: Exception) {
            Log.w(tag, "Spring $key failed: ${e.message}")
        }
    }

    /** Resizes the window to the settled pill; skips while a spring runs. */
    private fun maybeSettleWindow() {
        if (!attached) return
        if (springs.values.any { it.isRunning }) return
        layoutWindow(final = true)
    }

    /** True when the new state is smaller than what is on screen now. */
    private fun isShrinking(state: IslandState): Boolean {
        val target = targetSize(state)
        return target[0] <= currentWidth + 1f && target[1] <= currentHeight + 1f
    }

    /** Fades the old card out, then fades the compact pill back in. */
    private fun fadeContentOut() {
        content.animate().cancel()
        content.animate().alpha(0f).setDuration(100).start()
        ticker.removeCallbacks(fadeContentBack)
        ticker.postDelayed(fadeContentBack, 105L)
    }

    /** Clears any sideways offset left over from a horizontal swipe. */
    private fun resetHorizontalSwipe() {
        if (pill.translationX != 0f) pill.translationX = 0f
    }

    private fun animateContentIn(hidden: Boolean) {
        content.animate().cancel()
        if (hidden) {
            content.animate().alpha(0f).setDuration(140).start()
            return
        }
        content.alpha = 0f
        content.scaleX = 0.92f
        content.scaleY = 0.92f
        content.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .setStartDelay(60)
            .setDuration(190)
            .setInterpolator(DecelerateInterpolator())
            .start()
    }

    private fun cancelSprings() {
        springs.values.forEach { it.cancel() }
        springs.clear()
    }

    // -------------------------------------------------------------- gestures

    private fun pressIn() {
        if (currentState == IslandState.HIDDEN) return
        pill.animate().cancel()
        pill.animate().scaleX(0.96f).scaleY(0.96f).setDuration(90).start()
        pill.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }

    private fun pressOut() {
        if (currentState == IslandState.HIDDEN) return
        pill.animate().scaleX(1f).scaleY(1f).setDuration(200)
            .setInterpolator(DecelerateInterpolator()).start()
    }

    // --------------------------------------------------------------- ticking

    private fun startProgress() {
        ticker.removeCallbacks(progressTick)
        ticker.post(progressTick)
    }

    private fun stopProgress() = ticker.removeCallbacks(progressTick)

    // --------------------------------------------------------------- bubble

    private fun updateBubble() {
        // The side bubble hides when the island grows. A wide card must stay
        // centered, so it never pushes the island to one side.
        val allowed = currentState == IslandState.COMPACT ||
            currentState == IslandState.TIMER ||
            currentState == IslandState.CALL_ONGOING
        val data = bubbleData
        if (ducked || !allowed || data == null) {
            hideBubble()
            return
        }
        if (data.avatar != null) {
            bubbleAvatar.visibility = View.VISIBLE
            bubbleAvatar.setAvatar(data.avatar)
            bubbleGlyph.visibility = View.GONE
            bubbleIcon.visibility = View.GONE
        } else if (data.iconRes != null) {
            bubbleAvatar.visibility = View.GONE
            bubbleGlyph.visibility = View.GONE
            bubbleIcon.setImageResource(data.iconRes)
            bubbleIcon.visibility = View.VISIBLE
        } else {
            bubbleAvatar.visibility = View.GONE
            bubbleIcon.visibility = View.GONE
            bubbleGlyph.visibility = View.VISIBLE
            bubbleGlyph.text = data.glyph
        }
        attachBubble()
        layoutWindow()
        layoutBubble()
    }

    private fun attachBubble() {
        if (bubbleAttached) return
        try {
            windowManager.addView(bubbleRoot, bubbleParams())
            bubbleAttached = true
            bubbleCircle.scaleX = 0.55f
            bubbleCircle.scaleY = 0.55f
            animateBubbleSpring()
        } catch (e: Exception) {
            bubbleAttached = false
            Log.w(tag, "Bubble add failed: ${e.message}")
        }
    }

    private fun hideBubble() {
        if (!bubbleAttached) return
        try {
            windowManager.removeView(bubbleRoot)
        } catch (e: Exception) {
            Log.w(tag, "Bubble remove failed: ${e.message}")
        }
        bubbleAttached = false
        groupShift = 0f
        layoutWindow()
    }

    private fun animateBubbleSpring() {
        for (property in listOf(SpringAnimation.SCALE_X, SpringAnimation.SCALE_Y)) {
            try {
                val animation = SpringAnimation(bubbleCircle, property, 1f)
                animation.spring = SpringForce(1f).apply {
                    stiffness = 380f
                    dampingRatio = 0.76f
                }
                animation.start()
            } catch (e: Exception) {
                Log.w(tag, "Bubble spring failed: ${e.message}")
            }
        }
    }

    private fun bubbleParams(): WindowManager.LayoutParams {
        val size = dpInt(BUBBLE_SIZE_DP + 10f)
        return WindowManager.LayoutParams(
            size,
            size,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                fitInsetsTypes = 0
            }
        }
    }

    private fun layoutBubble() {
        if (!bubbleAttached) return
        val size = dpInt(BUBBLE_SIZE_DP + 10f)
        // Place the bubble at the final pill size, so it does not chase a
        // spring animation with one window move per frame.
        val target = targetSize(currentState)
        val layout = bubbleRoot.layoutParams as? WindowManager.LayoutParams ?: return
        layout.width = size
        layout.height = size
        layout.x = if (bubbleOnLeft) {
            (lastPillLeft - size + dp(5f)).roundToInt()
        } else {
            (lastPillLeft + target[0] + dp(2f) - dp(5f)).roundToInt()
        }
        layout.y = (lastPillTop + target[1] / 2f - size / 2f).roundToInt()
        try {
            windowManager.updateViewLayout(bubbleRoot, layout)
        } catch (e: Exception) {
            Log.w(tag, "Bubble update failed: ${e.message}")
        }
    }

    // --------------------------------------------------------------- content

    private fun sendReply() {
        val text = replyInput.text?.toString()?.trim().orEmpty()
        if (text.isEmpty()) return
        callback.onReply(text)
        replyInput.setText("")
    }

    private fun activateReplyInput() {
        setKeyboardFocus(true)
        root.post {
            replyInput.requestFocus()
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.showSoftInput(replyInput, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    private fun setKeyboardFocus(active: Boolean) {
        if (keyboardOpen == active) return
        keyboardOpen = active
        if (!active) {
            replyInput.clearFocus()
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            try {
                imm?.hideSoftInputFromWindow(root.windowToken, 0)
            } catch (e: Exception) {
                Log.w(tag, "Hide keyboard failed: ${e.message}")
            }
        }
        applyWindowFlags()
    }

    private fun startPulse() {
        if (pulseSet != null) return
        acceptButton.scaleX = 1f
        acceptButton.scaleY = 1f
        val scaleX = android.animation.ObjectAnimator.ofFloat(acceptButton, "scaleX", 1f, 1.08f)
            .apply {
                duration = 900
                repeatCount = android.animation.ValueAnimator.INFINITE
                repeatMode = android.animation.ValueAnimator.REVERSE
            }
        val scaleY = android.animation.ObjectAnimator.ofFloat(acceptButton, "scaleY", 1f, 1.08f)
            .apply {
                duration = 900
                repeatCount = android.animation.ValueAnimator.INFINITE
                repeatMode = android.animation.ValueAnimator.REVERSE
            }
        val set = android.animation.AnimatorSet().apply { playTogether(scaleX, scaleY) }
        set.start()
        pulseSet = set
    }

    private var pulseSet: android.animation.AnimatorSet? = null

    private fun stopPulse() {
        pulseSet?.cancel()
        pulseSet = null
        acceptButton.scaleX = 1f
        acceptButton.scaleY = 1f
    }

    private fun glyphIcon(glyph: String): Int? = when {
        glyph.contains("🔦") -> R.drawable.ic_ios_flashlight
        glyph.contains("🌙") -> R.drawable.ic_ios_moon
        glyph.contains("🪫") -> R.drawable.ic_ios_battery_low
        glyph.contains("⚡") -> R.drawable.ic_ios_bolt
        glyph.contains("🔔") || glyph.contains("📳") || glyph.contains("🔕") ->
            R.drawable.ic_ios_bell
        else -> null
    }

    /** m:ss, or h:mm:ss for long tracks. */
    private fun formatClock(totalSeconds: Long): String {
        val safe = totalSeconds.coerceAtLeast(0)
        val hours = safe / 3600
        val minutes = (safe % 3600) / 60
        val rest = safe % 60
        return if (hours > 0) String.format("%d:%02d:%02d", hours, minutes, rest)
        else String.format("%d:%02d", minutes, rest)
    }

    private fun badgeDrawable(whatsapp: Boolean): GradientDrawable {
        return if (whatsapp) {
            GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#25D366"))
            }
        } else {
            GradientDrawable(
                GradientDrawable.Orientation.BL_TR,
                intArrayOf(
                    Color.parseColor("#F58529"),
                    Color.parseColor("#DD2A7B"),
                    Color.parseColor("#8134AF")
                )
            ).apply {
                shape = GradientDrawable.OVAL
            }
        }
    }

    private fun setArt(view: ImageView, bitmap: Bitmap?) {
        if (bitmap != null) {
            view.setImageBitmap(bitmap)
        } else {
            view.setImageDrawable(null)
        }
    }

    private fun roundedArt(radius: Float): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        setColor(Color.parseColor("#2C2C2E"))
        cornerRadius = radius
    }

    private fun round(color: Int, radius: Float): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        setColor(color)
        cornerRadius = radius
    }

    private fun fill(): FrameLayout.LayoutParams = FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.MATCH_PARENT
    )

    private fun dp(value: Float): Float = value * metrics.density
    private fun dpInt(value: Float): Int = dp(value).roundToInt()

    /** Reads the live screen size and camera cutout for the current rotation. */
    private fun refreshDisplay() {
        try {
            val display = displayManager.getDisplay(Display.DEFAULT_DISPLAY) ?: return
            @Suppress("DEPRECATION")
            display.getRealMetrics(metrics)
            val cutout = display.cutout
            cutoutBounds = cutout?.boundingRects?.firstOrNull { !it.isEmpty }
        } catch (e: Exception) {
            Log.w(tag, "Display read failed: ${e.message}")
        }
    }

    companion object {
        private val HAIRLINE = Color.parseColor("#1C1C1E")
        private val GRAY = Color.parseColor("#8E8E93")
        private val GREEN = Color.parseColor("#34C759")
        private         val ORANGE = Color.parseColor("#FF9F0A")
        const val BUBBLE_SIZE_DP = 40f


        const val KIND_MEDIA = "media"
        const val KIND_CHARGING = "charging"
        const val KIND_BLUETOOTH = "bluetooth"
        const val KIND_MESSAGE = "message"
        const val KIND_TIMER = "timer"
        const val KIND_GLIMPSE = "glimpse"
        const val KIND_CALL = "call"
        const val KIND_QUICK = "quick"
        const val KIND_HOTSPOT = "hotspot"
        const val KIND_TORCH = "torch"
        const val KIND_MAP = "map"
        const val KIND_RINGER = "ringer"
        const val KIND_LIVE = "live"
        const val KIND_ALARM = "alarm"
        const val KIND_REST = "rest"
        const val KIND_PARKING = "parking"
        const val KIND_STOPWATCH = "stopwatch"
    }
}
