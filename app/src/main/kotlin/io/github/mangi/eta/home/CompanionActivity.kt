package io.github.mangi.eta.home

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.voice.EtaAssistantOverlayService
import io.github.mangi.eta.ui.MainActivity
import kotlin.math.abs

/**
 * Full-screen interactive animated companion room.
 * Supports tap zones (headpat vs wave vs pose), double-tap heart combo,
 * horizontal head-rubbing petting, swipe up jump-wave, swipe down Quick Ask,
 * swipe left/right pose cycling, long-press listening, plus quick gesture buttons.
 */
class CompanionActivity : Activity() {

    private lateinit var root: FrameLayout
    private lateinit var character: CompanionCharacterView
    private lateinit var speechBubble: TextView
    private lateinit var floatBtn: Button
    private lateinit var backdropBtn: Button

    private val handler = Handler(Looper.getMainLooper())
    private var fadeCaptionRunnable: Runnable? = null
    private var lastTapTime = 0L
    private var pendingSingleTap: Runnable? = null
    private var comboIndex = 0
    private var darkBackdrop = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window?.apply {
            addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
            statusBarColor = Color.TRANSPARENT
            navigationBarColor = Color.parseColor("#E60D1020")
            @Suppress("DEPRECATION")
            decorView.systemUiVisibility =
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
        }

        root = FrameLayout(this)
        applyBackdrop()

        val mainCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(16), dp(42), dp(16), dp(18))
            clipChildren = false
            clipToPadding = false
        }

        // Top bar
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }
        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val titleText = TextView(this).apply {
            text = "Your Companion"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            typeface = Typeface.DEFAULT_BOLD
        }
        val subtitleText = TextView(this).apply {
            text = "Tap, rub her head, double-tap or swipe!"
            setTextColor(Color.parseColor("#C7CBE6"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
        }
        titleCol.addView(titleText)
        titleCol.addView(subtitleText)

        backdropBtn = makePill("Light", dark = true) {
            darkBackdrop = !darkBackdrop
            applyBackdrop()
            backdropBtn.text = if (darkBackdrop) "Light" else "Dark"
        }
        val chatBtn = makePill("Chat", dark = true) {
            startActivity(
                Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            )
        }
        (chatBtn.layoutParams as LinearLayout.LayoutParams).marginStart = dp(8)

        topBar.addView(titleCol)
        topBar.addView(backdropBtn)
        topBar.addView(chatBtn)
        mainCol.addView(topBar)

        // Speech caption pill
        speechBubble = TextView(this).apply {
            text = "Hey! I'm awake — tap me!"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.DEFAULT_BOLD
            setBackgroundResource(R.drawable.bg_quick_card)
            setPadding(dp(18), dp(10), dp(18), dp(10))
            gravity = Gravity.CENTER
            elevation = dp(4).toFloat()
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(14)
            }
            setOnClickListener {
                character.playTalk(1400L, haptic = true)
                showCaption(CHAT_LINES.random())
            }
        }
        mainCol.addView(speechBubble)

        // Main interactive character stage
        character = CompanionCharacterView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f,
            ).apply {
                topMargin = dp(4)
                bottomMargin = dp(6)
            }
        }
        setupGestures(character)
        mainCol.addView(character)

        // Gesture action chips row
        val chipScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                bottomMargin = dp(10)
            }
        }
        val chipRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val gestureChips = listOf(
            "Wave" to {
                character.playWave()
                showCaption(WAVE_LINES.random())
            },
            "Peace" to {
                character.playPeaceWink()
                showCaption("Peace & good vibes!")
            },
            "Heart" to {
                character.playHeart()
                showCaption(HEART_LINES.random())
            },
            "Headpat" to {
                character.playHeadpat()
                showCaption(HEADPAT_LINES.random())
            },
            "Pose" to {
                character.playSignaturePose()
                showCaption("That's the signature look!")
            },
            "Think" to {
                character.playThinking(2400L)
                showCaption("Hmm... what are we doing?")
            },
            "Talk" to {
                character.playTalk(1700L, haptic = true)
                showCaption(CHAT_LINES.random())
            },
            "Jump" to {
                character.playJumpWave()
                showCaption("Woo! Let's go!")
            },
        )
        gestureChips.forEachIndexed { idx, (label, action) ->
            val btn = makePill(label, dark = true) { action() }
            if (idx > 0) (btn.layoutParams as LinearLayout.LayoutParams).marginStart = dp(8)
            chipRow.addView(btn)
        }
        chipScroll.addView(chipRow)
        mainCol.addView(chipScroll)

        // Bottom control dock
        val dock = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.bg_quick_card)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }

        val voiceBtn = makePill("Voice", dark = true) {
            if (Settings.canDrawOverlays(this)) {
                character.playThinking(1600L)
                showCaption("I'm listening...")
                runCatching { EtaAssistantOverlayService.show(this, null) }
            } else {
                requestOverlayPermission("Allow 'Display over other apps' for voice overlay.")
            }
        }

        floatBtn = makePill(floatLabel(), dark = true) {
            if (!Settings.canDrawOverlays(this)) {
                requestOverlayPermission("Allow 'Display over other apps' so she can float on your home screen.")
            } else {
                FloatingAssistantService.toggle(this)
                floatBtn.text = floatLabel()
                if (FloatingAssistantService.isRunning) {
                    character.playJumpWave()
                    showCaption("Yay! I'm on your home screen now!")
                } else {
                    character.playWave()
                    showCaption("Okay, I'll hang out right here!")
                }
            }
        }
        (floatBtn.layoutParams as LinearLayout.LayoutParams).marginStart = dp(8)

        val spacer = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
        }

        val askBtn = Button(this).apply {
            text = "Ask AI"
            isAllCaps = false
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.DEFAULT_BOLD
            setBackgroundResource(R.drawable.bg_assistant_orb)
            setPadding(dp(20), dp(9), dp(20), dp(9))
            setOnClickListener {
                character.playThinking(1500L)
                startActivity(
                    Intent(this@CompanionActivity, QuickAssistantActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                )
            }
        }

        dock.addView(voiceBtn)
        dock.addView(floatBtn)
        dock.addView(spacer)
        dock.addView(askBtn)
        mainCol.addView(dock)

        root.addView(mainCol)
        setContentView(root)

        character.postDelayed({
            character.playWave(haptic = false)
            showCaption("Hey! Tap or swipe me!")
        }, 280L)
    }

    override fun onResume() {
        super.onResume()
        if (::floatBtn.isInitialized) {
            floatBtn.text = floatLabel()
        }
    }

    override fun onDestroy() {
        fadeCaptionRunnable?.let { handler.removeCallbacks(it) }
        pendingSingleTap?.let { handler.removeCallbacks(it) }
        super.onDestroy()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupGestures(target: CompanionCharacterView) {
        var downX = 0f
        var downY = 0f
        var lastX = 0f
        var totalRubX = 0f
        var lastRubBurstMs = 0L
        var moved = false
        var longPressed = false
        var directionReversals = 0
        var lastDir = 0

        val longPressTask = Runnable {
            if (!moved) {
                longPressed = true
                target.playThinking(2600L)
                showCaption("Hmm? What can I help with?")
            }
        }

        target.setOnTouchListener { view, event ->
            val h = view.height.coerceAtLeast(1)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.x
                    downY = event.y
                    lastX = event.x
                    totalRubX = 0f
                    directionReversals = 0
                    lastDir = 0
                    moved = false
                    longPressed = false
                    handler.postDelayed(longPressTask, 520L)
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = event.x - downX
                    val dy = event.y - downY
                    val stepX = event.x - lastX
                    lastX = event.x
                    if (abs(dx) > dp(12) || abs(dy) > dp(12)) {
                        moved = true
                        handler.removeCallbacks(longPressTask)
                    }
                    // Detect petting rub across her cap/head (top 30%)
                    if (downY < h * 0.32f && abs(stepX) > dp(3)) {
                        val dir = if (stepX > 0) 1 else -1
                        if (lastDir != 0 && dir != lastDir) directionReversals++
                        lastDir = dir
                        totalRubX += abs(stepX)
                        target.setDragTilt(stepX * 0.35f)
                        val now = System.currentTimeMillis()
                        if ((directionReversals >= 1 || totalRubX > dp(60)) && now - lastRubBurstMs > 550L) {
                            lastRubBurstMs = now
                            target.playHeadpat(haptic = false)
                            target.spawnHeartBurst(yRatio = 0.14f)
                            showCaption(HEADPAT_LINES.random())
                        }
                    } else if (moved) {
                        target.setDragTilt((dx / view.width.coerceAtLeast(1)) * 14f)
                    }
                    true
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(longPressTask)
                    target.resetTiltAnimated()
                    if (event.actionMasked != MotionEvent.ACTION_UP || longPressed) return@setOnTouchListener true

                    val dx = event.x - downX
                    val dy = event.y - downY
                    val rubTriggered = downY < h * 0.32f && directionReversals >= 1

                    if (!rubTriggered && moved) {
                        when {
                            dy < -dp(72) && abs(dy) > abs(dx) -> {
                                target.playJumpWave()
                                showCaption("Yay! Big energy!")
                            }
                            dy > dp(82) && abs(dy) > abs(dx) -> {
                                target.playThinking(1400L)
                                showCaption("Let's get something done!")
                                startActivity(
                                    Intent(this, QuickAssistantActivity::class.java)
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                                )
                            }
                            abs(dx) > dp(72) -> {
                                if (dx > 0) {
                                    target.playPeaceWink()
                                    showCaption("Smooth move!")
                                } else {
                                    target.playSignaturePose()
                                    showCaption("Like this pose?")
                                }
                            }
                        }
                    } else if (!rubTriggered && !moved) {
                        val now = System.currentTimeMillis()
                        if (now - lastTapTime < 280L) {
                            pendingSingleTap?.let { handler.removeCallbacks(it) }
                            pendingSingleTap = null
                            lastTapTime = 0L
                            handleDoubleTap()
                        } else {
                            lastTapTime = now
                            val ratioY = downY / h
                            val task = Runnable {
                                pendingSingleTap = null
                                handleZoneTap(ratioY)
                            }
                            pendingSingleTap = task
                            handler.postDelayed(task, 250L)
                        }
                    }
                    true
                }

                else -> false
            }
        }
    }

    private fun handleZoneTap(ratioY: Float) {
        when {
            ratioY < 0.28f -> {
                character.playHeadpat()
                showCaption(HEADPAT_LINES.random())
            }
            ratioY < 0.56f -> {
                character.playWave()
                showCaption(WAVE_LINES.random())
            }
            else -> {
                if (comboIndex % 2 == 0) {
                    character.playPeaceWink()
                    showCaption("Gotchu! Ready when you are!")
                } else {
                    character.playSignaturePose()
                    showCaption("Feeling confident today!")
                }
                comboIndex++
            }
        }
    }

    private fun handleDoubleTap() {
        when (comboIndex % 3) {
            0 -> {
                character.playHeart()
                showCaption(HEART_LINES.random())
            }
            1 -> {
                character.playJumpWave()
                showCaption("Hey hey! Double tap!")
            }
            else -> {
                character.playTalk(1700L, haptic = true)
                showCaption(CHAT_LINES.random())
            }
        }
        comboIndex++
    }

    private fun showCaption(text: String) {
        fadeCaptionRunnable?.let { handler.removeCallbacks(it) }
        speechBubble.text = text
        speechBubble.animate().cancel()
        speechBubble.scaleX = 0.94f
        speechBubble.scaleY = 0.94f
        speechBubble.alpha = 0.6f
        speechBubble.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(180L).start()
    }

    private fun applyBackdrop() {
        val bg = if (darkBackdrop) {
            GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(
                    Color.parseColor("#251942"),
                    Color.parseColor("#13172B"),
                    Color.parseColor("#0A0D18"),
                ),
            )
        } else {
            GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(
                    Color.parseColor("#FF9EC7"),
                    Color.parseColor("#B889F4"),
                    Color.parseColor("#4B3F8E"),
                ),
            )
        }
        root.background = bg
    }

    private fun floatLabel(): String =
        if (FloatingAssistantService.isRunning) "Hide Float" else "Float Home"

    private fun makePill(label: String, dark: Boolean, onClick: () -> Unit): Button =
        Button(this).apply {
            text = label
            isAllCaps = false
            minHeight = dp(34)
            minWidth = 0
            setTextColor(if (dark) Color.parseColor("#F1F3FF") else Color.parseColor("#1B1D2E"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setBackgroundResource(R.drawable.bg_quick_pill)
            setPadding(dp(13), dp(6), dp(13), dp(6))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
            setOnClickListener { onClick() }
        }

    private fun requestOverlayPermission(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        val permIntent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:$packageName"),
        )
        runCatching { startActivity(permIntent) }
    }

    private fun dp(value: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP,
        value.toFloat(),
        resources.displayMetrics,
    ).toInt()

    companion object {
        private val WAVE_LINES = listOf(
            "Hey! What's on your mind?",
            "Hi there! Good to see you!",
            "Hey! Need a hand?",
            "Wave back at me!",
        )
        private val HEADPAT_LINES = listOf(
            "Hehe, stop it~",
            "Aww thanks!",
            "Okay, I like that!",
            "Careful with my cap!",
        )
        private val HEART_LINES = listOf(
            "Sending good vibes!",
            "Always got your back!",
            "Love hanging out with you!",
        )
        private val CHAT_LINES = listOf(
            "Tap Ask AI and let's chat!",
            "Ready whenever you are!",
            "Want me to float on your home screen?",
        )
    }
}
