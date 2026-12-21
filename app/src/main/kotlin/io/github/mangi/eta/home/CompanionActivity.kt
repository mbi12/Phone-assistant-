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
 * Full-screen interactive 60 FPS bone-rigged companion stage mirroring companion-rigged.html.
 * Supports grabbing either hand directly (real-time 2-bone IK), rubbing/tapping her cap,
 * double-tapping to cheer, swiping up/down, live cursor/finger tracking, Bones toggle,
 * Dark/Pink/Light backdrops, and one-tap Float Home / Voice / Ask AI controls.
 */
class CompanionActivity : Activity() {

    private lateinit var root: FrameLayout
    private lateinit var character: CompanionCharacterView
    private lateinit var speechBubble: TextView
    private lateinit var floatBtn: Button
    private lateinit var backdropBtn: Button
    private lateinit var bonesBtn: Button

    private val handler = Handler(Looper.getMainLooper())
    private var lastTapTime = 0L
    private var pendingSingleTap: Runnable? = null
    private var bgIndex = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window?.apply {
            addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
            statusBarColor = Color.TRANSPARENT
            navigationBarColor = Color.parseColor("#E6090C17")
            @Suppress("DEPRECATION")
            decorView.systemUiVisibility =
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
        }

        root = FrameLayout(this)
        applyBackdrop()

        val mainCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(14), dp(42), dp(14), dp(16))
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
            text = "Live Rigged Companion"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18.5f)
            typeface = Typeface.DEFAULT_BOLD
        }
        val subtitleText = TextView(this).apply {
            text = "Grab either hand with IK · Tap or rub her cap!"
            setTextColor(Color.parseColor("#CFD4F2"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        }
        titleCol.addView(titleText)
        titleCol.addView(subtitleText)

        bonesBtn = makePill("Bones") {
            val next = !character.isShowingBones()
            character.setShowBones(next)
            bonesBtn.setBackgroundResource(if (next) R.drawable.bg_assistant_orb else R.drawable.bg_quick_pill)
        }
        backdropBtn = makePill("Dark") {
            bgIndex = (bgIndex + 1) % 3
            applyBackdrop()
            backdropBtn.text = when (bgIndex) {
                1 -> "Pink"
                2 -> "Light"
                else -> "Dark"
            }
        }
        (backdropBtn.layoutParams as LinearLayout.LayoutParams).marginStart = dp(6)

        val chatBtn = makePill("Chat") {
            startActivity(
                Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            )
        }
        (chatBtn.layoutParams as LinearLayout.LayoutParams).marginStart = dp(6)

        topBar.addView(titleCol)
        topBar.addView(bonesBtn)
        topBar.addView(backdropBtn)
        topBar.addView(chatBtn)
        mainCol.addView(topBar)

        // Speech caption pill
        speechBubble = TextView(this).apply {
            text = "Grab my hand, tap my head, or click Wave!"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.DEFAULT_BOLD
            setBackgroundResource(R.drawable.bg_quick_card)
            setPadding(dp(16), dp(9), dp(16), dp(9))
            gravity = Gravity.CENTER
            elevation = dp(4).toFloat()
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(12)
            }
            setOnClickListener {
                character.playTalk(2600L, haptic = true)
                showCaption("My head, hands, and body all move together!")
            }
        }
        mainCol.addView(speechBubble)

        // Main interactive bone-rigged character stage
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

        // Bone-rigged action buttons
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
        val actions = listOf(
            "Wave" to {
                character.playWave()
                showCaption(WAVE_LINES.random())
            },
            "Cheer" to {
                character.playCheer()
                showCaption("Woo! Let's go!")
            },
            "Shrug" to {
                character.playShrug()
                showCaption("Hey, works for me!")
            },
            "Talk" to {
                character.playTalk(2800L, haptic = true)
                showCaption("My head, hands, and body all move together!")
            },
            "Think" to {
                character.playThinking(2600L)
                showCaption("Hmm... what should we do next?")
            },
            "Headpat" to {
                character.playHeadpat()
                showCaption(HEADPAT_LINES.random())
            },
            "Relax" to {
                character.playRelax()
                showCaption("Relaxed idle — grab either hand to move me!")
            },
        )
        actions.forEachIndexed { idx, (label, fn) ->
            val btn = makePill(label) { fn() }
            if (idx > 0) (btn.layoutParams as LinearLayout.LayoutParams).marginStart = dp(7)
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

        val voiceBtn = makePill("Voice") {
            if (Settings.canDrawOverlays(this)) {
                character.playThinking(1800L)
                showCaption("I'm listening...")
                runCatching { EtaAssistantOverlayService.show(this, null) }
            } else {
                requestOverlayPermission("Allow 'Display over other apps' for voice overlay.")
            }
        }

        floatBtn = makePill(floatLabel()) {
            if (!Settings.canDrawOverlays(this)) {
                requestOverlayPermission("Allow 'Display over other apps' so she can float on your home screen.")
            } else {
                FloatingAssistantService.toggle(this)
                floatBtn.text = floatLabel()
                if (FloatingAssistantService.isRunning) {
                    character.playCheer()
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
            showCaption("Hey! Grab my hand or tap me!")
        }, 300L)
    }

    override fun onResume() {
        super.onResume()
        if (::floatBtn.isInitialized) {
            floatBtn.text = floatLabel()
        }
    }

    override fun onDestroy() {
        pendingSingleTap?.let { handler.removeCallbacks(it) }
        super.onDestroy()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupGestures(target: CompanionCharacterView) {
        var downX = 0f
        var downY = 0f
        var lastX = 0f
        var headRubReversals = 0
        var lastDir = 0
        var lastRubMs = 0L
        var moved = false
        var longPressed = false
        var grabbedHand = false

        val longPressTask = Runnable {
            if (!moved && !grabbedHand) {
                longPressed = true
                target.playThinking(2600L)
                showCaption("Hmm? What can I help with?")
            }
        }

        target.setOnTouchListener { view, event ->
            val w = view.width.coerceAtLeast(1).toFloat()
            val h = view.height.coerceAtLeast(1).toFloat()

            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.x
                    downY = event.y
                    lastX = event.x
                    headRubReversals = 0
                    lastDir = 0
                    moved = false
                    longPressed = false
                    target.setGaze((event.x / w - 0.5f) * 2f, (event.y / h - 0.5f) * 2f)

                    grabbedHand = target.tryGrabHand(event.x, event.y, radiusDp = 46f)
                    if (grabbedHand) {
                        showCaption("Whoa! Move my hand around!")
                    } else {
                        handler.postDelayed(longPressTask, 520L)
                    }
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    target.setGaze((event.x / w - 0.5f) * 2f, (event.y / h - 0.5f) * 2f)
                    if (grabbedHand) {
                        target.dragHandTo(event.x, event.y)
                        return@setOnTouchListener true
                    }

                    val dx = event.x - downX
                    val dy = event.y - downY
                    val sx = event.x - lastX
                    lastX = event.x
                    if (abs(dx) > dp(12) || abs(dy) > dp(12)) {
                        moved = true
                        handler.removeCallbacks(longPressTask)
                    }
                    if (target.isHeadZone(downY) && abs(sx) > dp(3)) {
                        val dir = if (sx > 0) 1 else -1
                        if (lastDir != 0 && dir != lastDir) headRubReversals++
                        lastDir = dir
                        val now = System.currentTimeMillis()
                        if (headRubReversals >= 1 && now - lastRubMs > 700L) {
                            lastRubMs = now
                            target.playHeadpat(haptic = false)
                            target.spawnHeartBurst()
                            showCaption(HEADPAT_LINES.random())
                        }
                    }
                    true
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(longPressTask)
                    target.setGaze(0f, 0f)
                    if (grabbedHand) {
                        grabbedHand = false
                        target.releaseHand()
                        showCaption("Hehe, letting go!")
                        return@setOnTouchListener true
                    }
                    if (event.actionMasked != MotionEvent.ACTION_UP || longPressed) return@setOnTouchListener true

                    val dx = event.x - downX
                    val dy = event.y - downY
                    val rubTriggered = target.isHeadZone(downY) && headRubReversals >= 1
                    if (!rubTriggered && moved) {
                        when {
                            dy < -dp(72) && abs(dy) > abs(dx) -> {
                                target.playCheer()
                                showCaption("Woo! Let's go!")
                            }
                            dy > dp(82) && abs(dy) > abs(dx) -> {
                                target.playThinking(1400L)
                                showCaption("Let's get something done!")
                                startActivity(
                                    Intent(this, QuickAssistantActivity::class.java)
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                                )
                            }
                        }
                    } else if (!rubTriggered && !moved) {
                        val now = System.currentTimeMillis()
                        if (now - lastTapTime < 260L) {
                            pendingSingleTap?.let { handler.removeCallbacks(it) }
                            pendingSingleTap = null
                            lastTapTime = 0L
                            target.playCheer()
                            showCaption("Woo! Double tap!")
                        } else {
                            lastTapTime = now
                            val isHead = target.isHeadZone(downY)
                            val task = Runnable {
                                pendingSingleTap = null
                                if (isHead) {
                                    target.playHeadpat()
                                    showCaption(HEADPAT_LINES.random())
                                } else if (downY < h * 0.65f) {
                                    target.playWave()
                                    showCaption(WAVE_LINES.random())
                                } else {
                                    target.playShrug()
                                    showCaption("Hey, works for me!")
                                }
                            }
                            pendingSingleTap = task
                            handler.postDelayed(task, 240L)
                        }
                    }
                    true
                }

                else -> false
            }
        }
    }

    private fun showCaption(text: String) {
        speechBubble.text = text
        speechBubble.animate().cancel()
        speechBubble.scaleX = 0.94f
        speechBubble.scaleY = 0.94f
        speechBubble.alpha = 0.7f
        speechBubble.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(170L).start()
    }

    private fun applyBackdrop() {
        val colors = when (bgIndex) {
            1 -> intArrayOf(
                Color.parseColor("#FFB3D4"),
                Color.parseColor("#B784F5"),
                Color.parseColor("#47398A"),
            )
            2 -> intArrayOf(
                Color.parseColor("#E6EEFC"),
                Color.parseColor("#B6C8EB"),
                Color.parseColor("#5C6E99"),
            )
            else -> intArrayOf(
                Color.parseColor("#2F1F54"),
                Color.parseColor("#14182D"),
                Color.parseColor("#090C17"),
            )
        }
        root.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, colors)
    }

    private fun floatLabel(): String =
        if (FloatingAssistantService.isRunning) "Hide Float" else "Float Home"

    private fun makePill(label: String, onClick: () -> Unit): Button =
        Button(this).apply {
            text = label
            isAllCaps = false
            minHeight = dp(34)
            minWidth = 0
            setTextColor(Color.parseColor("#F1F3FF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setBackgroundResource(R.drawable.bg_quick_pill)
            setPadding(dp(11), dp(6), dp(11), dp(6))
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
            "Hey! Real smooth wave!",
            "Hi there!",
            "How natural does that feel?",
        )
        private val HEADPAT_LINES = listOf(
            "Hehe, stop it~",
            "Aww thanks!",
            "Careful with my cap!",
        )
    }
}
