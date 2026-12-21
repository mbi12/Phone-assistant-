package io.github.mangi.eta.home

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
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
 * Lightweight translucent card floating right over the home screen or active app.
 * Uses pure Android views for instant open speed and full Android 10 compatibility.
 */
class QuickAssistantActivity : Activity() {

    private lateinit var bubbleButton: Button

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
        }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_quick_card)
            setPadding(dp(18), dp(16), dp(18), dp(16))
            isClickable = true
            isFocusable = true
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
        val fullAppBtn = makePillButton("Open App") {
            startActivity(
                Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            )
            finish()
        }
        header.addView(title)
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
                requestOverlayPermission("Allow 'Display over other apps' to turn on the floating bubble.")
            } else {
                FloatingAssistantService.toggle(this)
                bubbleButton.text = bubbleLabel()
                Toast.makeText(
                    this,
                    if (FloatingAssistantService.isRunning) "Floating bubble enabled" else "Floating bubble hidden",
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

        val cardLp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM,
        ).apply {
            leftMargin = dp(12)
            rightMargin = dp(12)
            bottomMargin = dp(20)
        }
        root.addView(card, cardLp)
        setContentView(root)
        input.requestFocus()
    }

    override fun onResume() {
        super.onResume()
        if (::bubbleButton.isInitialized) {
            bubbleButton.text = bubbleLabel()
        }
    }

    private fun bubbleLabel(): String =
        if (FloatingAssistantService.isRunning) "Hide Bubble" else "Float Bubble"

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
            Toast.makeText(this, "Type a message first", Toast.LENGTH_SHORT).show()
            return
        }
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
