package io.github.mangi.eta.home

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.voice.EtaAssistantOverlayService
import io.github.mangi.eta.ui.MainActivity

/**
 * Lightweight translucent card floating right over the home screen or active app,
 * with your animated companion peeking above the card and reacting in real time.
 */
class QuickAssistantActivity : Activity() {

    private lateinit var bubbleButton: Button
    private lateinit var companionPeek: CompanionCharacterView
    private var tapCycle = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window?.apply {
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            statusBarColor = Color.TRANSPARENT
            navigationBarColor = Color.parseColor("#CC0E1117")
        }

        if (intent?.getBooleanExtra(EXTRA_START_VOICE, false) == true) {
            if (Settings.canDrawOverlays(this)) {
                runCatching { EtaAssistantOverlayService.show(this, null) }
                finish()
                return
            } else {
                requestOverlayPermission("Allow 'Display over other apps' for the voice overlay.")
            }
        }

        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#7A000000"))
            setOnClickListener { finish() }
            clipChildren = false
            clipToPadding = false
        }

        val bottomStack = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            clipChildren = false
            clipToPadding = false
        }

        // Companion peeking right over the top edge of the card!
        companionPeek = CompanionCharacterView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(138), dp(176)).apply {
                bottomMargin = -dp(24)
            }
            contentDescription = "Tap your companion"
            setOnClickListener {
                when (tapCycle % 4) {
                    0 -> playWave()
                    1 -> playPeaceWink()
                    2 -> playHeart()
                    else -> playSignaturePose()
                }
                tapCycle++
            }
        }
        bottomStack.addView(companionPeek)

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_quick_card)
            setPadding(dp(18), dp(16), dp(18), dp(16))
            isClickable = true
            isFocusable = true
            elevation = dp(8).toFloat()
        }

        // Header row
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = TextView(this).apply {
            text = "Your Assistant"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val interactBtn = makePillButton("Interact") {
            startActivity(
                Intent(this, CompanionActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            )
            finish()
        }
        val fullAppBtn = makePillButton("Open App") {
            startActivity(
                Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            )
            finish()
        }
        (fullAppBtn.layoutParams as LinearLayout.LayoutParams).marginStart = dp(6)
        header.addView(title)
        header.addView(interactBtn)
        header.addView(fullAppBtn)
        card.addView(header)

        // Input box
        val input = EditText(this).apply {
            hint = "Ask anything or give a phone task..."
            setHintTextColor(Color.parseColor("#9BA6BC"))
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setBackgroundResource(R.drawable.bg_quick_pill)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            maxLines = 3
            inputType = InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or
                InputType.TYPE_TEXT_FLAG_MULTI_LINE
            imeOptions = EditorInfo.IME_ACTION_SEND
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(12)
            }
        }
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                if (!s.isNullOrBlank() && companionPeek.getCurrentPose() != CompanionCharacterView.Pose.THINKING) {
                    companionPeek.playThinking(holdMs = 3000L, haptic = false)
                }
            }
        })
        input.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                sendPrompt(input.text?.toString().orEmpty())
                true
            } else {
                false
            }
        }
        card.addView(input)

        // Quick prompt chips
        val chipScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(10)
            }
        }
        val chipRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        val quickPrompts = listOf(
            "What can you help me with?",
            "Set a reminder for later",
            "Create a quick note",
            "Help me plan my day",
        )
        quickPrompts.forEachIndexed { idx, prompt ->
            val chip = makePillButton(prompt) { sendPrompt(prompt) }
            if (idx > 0) {
                (chip.layoutParams as LinearLayout.LayoutParams).marginStart = dp(8)
            }
            chipRow.addView(chip)
        }
        chipScroll.addView(chipRow)
        card.addView(chipScroll)

        // Action row
        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(12)
            }
        }
        val voiceBtn = makePillButton("Voice") {
            if (Settings.canDrawOverlays(this)) {
                runCatching { EtaAssistantOverlayService.show(this, null) }
                finish()
            } else {
                requestOverlayPermission("Allow 'Display over other apps' to use voice overlay.")
            }
        }
        bubbleButton = makePillButton(bubbleLabel()) {
            if (!Settings.canDrawOverlays(this)) {
                requestOverlayPermission("Allow 'Display over other apps' so she can float on your home screen.")
            } else {
                FloatingAssistantService.toggle(this)
                bubbleButton.text = bubbleLabel()
                if (FloatingAssistantService.isRunning) {
                    companionPeek.playHeart()
                } else {
                    companionPeek.playWave()
                }
                Toast.makeText(
                    this,
                    if (FloatingAssistantService.isRunning) "Companion floating on home screen" else "Floating companion hidden",
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
        (bubbleButton.layoutParams as LinearLayout.LayoutParams).marginStart = dp(8)

        val spacer = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
        }
        val sendBtn = Button(this).apply {
            text = "Ask"
            isAllCaps = false
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.DEFAULT_BOLD
            setBackgroundResource(R.drawable.bg_assistant_orb)
            setPadding(dp(20), dp(8), dp(20), dp(8))
            setOnClickListener { sendPrompt(input.text?.toString().orEmpty()) }
        }
        actions.addView(voiceBtn)
        actions.addView(bubbleButton)
        actions.addView(spacer)
        actions.addView(sendBtn)
        card.addView(actions)

        bottomStack.addView(
            card,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )

        val stackLp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM,
        ).apply {
            leftMargin = dp(12)
            rightMargin = dp(12)
            bottomMargin = dp(18)
        }
        root.addView(bottomStack, stackLp)
        setContentView(root)
        input.requestFocus()

        companionPeek.postDelayed({ companionPeek.playWave(haptic = false) }, 220L)
    }

    override fun onResume() {
        super.onResume()
        if (::bubbleButton.isInitialized) {
            bubbleButton.text = bubbleLabel()
        }
    }

    private fun bubbleLabel(): String =
        if (FloatingAssistantService.isRunning) "Hide Float" else "Float Home"

    private fun makePillButton(label: String, onClick: () -> Unit): Button =
        Button(this).apply {
            text = label
            isAllCaps = false
            minHeight = dp(34)
            minWidth = 0
            setTextColor(Color.parseColor("#E3ECFF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setBackgroundResource(R.drawable.bg_quick_pill)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
            setOnClickListener { onClick() }
        }

    private fun sendPrompt(raw: String) {
        val text = raw.trim()
        if (text.isEmpty()) {
            companionPeek.playPeaceWink()
            Toast.makeText(this, "Type a message first", Toast.LENGTH_SHORT).show()
            return
        }
        companionPeek.playTalk(400L, haptic = true)
        val intent = Intent(this, MainActivity::class.java).apply {
            action = Intent.ACTION_SEND
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        startActivity(intent)
        finish()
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
        const val EXTRA_START_VOICE = "start_voice"
    }
}
