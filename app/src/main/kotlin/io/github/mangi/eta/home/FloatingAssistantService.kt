package io.github.mangi.eta.home

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import io.github.mangi.eta.R
import kotlin.math.abs

/**
 * Always-on 60 FPS bone-rigged interactive companion floating transparently
 * over the home screen and apps (Android 10+ compatible).
 *
 * Gestures:
 *  - Grab either hand  -> drag & wave her arm directly with 2-bone IK
 *  - Drag her body     -> move anywhere, snaps softly to edge
 *  - Tap her cap/head  -> headpat sway + closed-eye smile + floating hearts
 *  - Tap face/body     -> realistic smooth wave hello
 *  - Double-tap        -> Cheer / Shrug / Talk combo
 *  - Long-press        -> attentive thinking pose + opens Quick Ask popup
 */
class FloatingAssistantService : Service() {

    private var windowManager: WindowManager? = null
    private var rootView: LinearLayout? = null
    private var speechView: TextView? = null
    private var companionView: CompanionCharacterView? = null
    private var layoutParams: WindowManager.LayoutParams? = null

    private val handler = Handler(Looper.getMainLooper())
    private var hideSpeechRunnable: Runnable? = null
    private var lastTapMs = 0L
    private var pendingSingleTap: Runnable? = null
    private var comboIndex = 0
    private var sizeMode = SIZE_MEDIUM

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        sizeMode = getSharedPreferences(PREFS, MODE_PRIVATE).getInt(KEY_SIZE, SIZE_MEDIUM)
        ensureNotificationChannel()
        startForegroundSafe()
        showCompanion()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_CYCLE_SIZE -> {
                sizeMode = (sizeMode + 1) % 3
                getSharedPreferences(PREFS, MODE_PRIVATE).edit().putInt(KEY_SIZE, sizeMode).apply()
                removeOverlay()
                showCompanion()
                speakBrief(sizeLabel())
                return START_STICKY
            }
            ACTION_WAVE -> {
                companionView?.playWave()
                speakBrief("Hey! I'm right here!")
                return START_STICKY
            }
        }
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (rootView == null) {
            showCompanion()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        hideSpeechRunnable?.let { handler.removeCallbacks(it) }
        pendingSingleTap?.let { handler.removeCallbacks(it) }
        removeOverlay()
        super.onDestroy()
    }

    private fun startForegroundSafe() {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun ensureNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Floating companion",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Keeps your bone-rigged companion interactive on your home screen."
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val immutable = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val interactIntent = Intent(this, CompanionActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val sizeIntent = Intent(this, FloatingAssistantService::class.java).setAction(ACTION_CYCLE_SIZE)
        val stopIntent = Intent(this, FloatingAssistantService::class.java).setAction(ACTION_STOP)

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Your companion is on screen")
            .setContentText("Grab her hand, tap to wave, or hold to ask.")
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(PendingIntent.getActivity(this, 10, interactIntent, immutable))
            .addAction(0, "Size", PendingIntent.getService(this, 11, sizeIntent, immutable))
            .addAction(0, "Hide", PendingIntent.getService(this, 12, stopIntent, immutable))
            .build()
    }

    private fun widthForMode(): Int = when (sizeMode) {
        SIZE_SMALL -> dp(122)
        SIZE_LARGE -> dp(216)
        else -> dp(164)
    }

    private fun heightForMode(): Int = (widthForMode() * 4) / 3

    private fun sizeLabel(): String = when (sizeMode) {
        SIZE_SMALL -> "Small size"
        SIZE_LARGE -> "Large size"
        else -> "Medium size"
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun showCompanion() {
        if (rootView != null || !Settings.canDrawOverlays(this)) return
        val wm = getSystemService(WindowManager::class.java) ?: return
        windowManager = wm

        val charW = widthForMode()
        val charH = heightForMode()
        val speechReserve = dp(42)
        val edgeMargin = dp(4)
        val dm = resources.displayMetrics

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM
            clipChildren = false
            clipToPadding = false
        }

        val speech = TextView(this).apply {
            text = "Hey there!"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT_BOLD
            setBackgroundResource(R.drawable.bg_quick_card)
            setPadding(dp(11), dp(5), dp(11), dp(5))
            gravity = Gravity.CENTER
            alpha = 0f
            visibility = View.INVISIBLE
            maxLines = 2
            elevation = dp(4).toFloat()
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                bottomMargin = dp(2)
            }
            setOnClickListener { openQuickAssistant() }
        }

        val character = CompanionCharacterView(this).apply {
            layoutParams = LinearLayout.LayoutParams(charW, charH)
            contentDescription = "Interactive rigged companion"
        }

        container.addView(speech)
        container.addView(character)

        val totalW = maxOf(charW, dp(164))
        val totalH = charH + speechReserve
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        val defaultX = dm.widthPixels - totalW - edgeMargin
        val defaultY = (dm.heightPixels * 0.42f).toInt()
        val startX = prefs.getInt(KEY_X, defaultX).coerceIn(0, (dm.widthPixels - totalW).coerceAtLeast(0))
        val startY = prefs.getInt(KEY_Y, defaultY).coerceIn(dp(24), (dm.heightPixels - totalH - dp(24)).coerceAtLeast(dp(24)))

        val params = WindowManager.LayoutParams(
            totalW,
            totalH,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = startX
            y = startY
        }

        val touchSlop = dp(10)
        var initialX = 0
        var initialY = 0
        var downRawX = 0f
        var downRawY = 0f
        var downLocalY = 0f
        var moved = false
        var longPressTriggered = false
        var grabbedHand = false

        val longPressRunnable = Runnable {
            if (!moved && !grabbedHand) {
                longPressTriggered = true
                character.playThinking(holdMs = 1500L)
                speakBrief("Listening...")
                openQuickAssistant()
            }
        }

        character.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    downRawX = event.rawX
                    downRawY = event.rawY
                    downLocalY = event.y
                    moved = false
                    longPressTriggered = false
                    grabbedHand = character.tryGrabHand(event.x, event.y, radiusDp = 34f)
                    if (grabbedHand) {
                        speakBrief("Whoa! Wave my hand!")
                    } else {
                        handler.postDelayed(longPressRunnable, 480L)
                    }
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    if (grabbedHand) {
                        character.dragHandTo(event.x, event.y)
                        return@setOnTouchListener true
                    }
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (!moved && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                        moved = true
                        handler.removeCallbacks(longPressRunnable)
                    }
                    if (moved) {
                        val metrics = resources.displayMetrics
                        params.x = (initialX + dx.toInt())
                            .coerceIn(-dp(20), (metrics.widthPixels - totalW + dp(20)).coerceAtLeast(0))
                        params.y = (initialY + dy.toInt())
                            .coerceIn(dp(20), (metrics.heightPixels - totalH - dp(12)).coerceAtLeast(dp(20)))
                        character.setGaze((dx / dp(80)).coerceIn(-1f, 1f), (dy / dp(80)).coerceIn(-1f, 1f))
                        runCatching { wm.updateViewLayout(container, params) }
                    }
                    true
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(longPressRunnable)
                    character.setGaze(0f, 0f)
                    if (grabbedHand) {
                        grabbedHand = false
                        character.releaseHand()
                        speakBrief("Hehe, letting go!")
                        return@setOnTouchListener true
                    }
                    if (event.actionMasked == MotionEvent.ACTION_UP && !moved && !longPressTriggered) {
                        val now = System.currentTimeMillis()
                        if (now - lastTapMs < 280L) {
                            pendingSingleTap?.let { handler.removeCallbacks(it) }
                            pendingSingleTap = null
                            lastTapMs = 0L
                            handleDoubleTap(character)
                        } else {
                            lastTapMs = now
                            val tappedHead = character.isHeadZone(downLocalY)
                            val tapTask = Runnable {
                                pendingSingleTap = null
                                handleSingleTap(character, tappedHead)
                            }
                            pendingSingleTap = tapTask
                            handler.postDelayed(tapTask, 250L)
                        }
                    } else if (moved) {
                        snapToEdge(wm, container, params, totalW, edgeMargin)
                    }
                    true
                }

                else -> false
            }
        }

        runCatching {
            wm.addView(container, params)
            rootView = container
            speechView = speech
            companionView = character
            layoutParams = params
            character.postDelayed({
                if (isRunning) {
                    character.playWave(haptic = false)
                    speakBrief("Hi! Grab my hand!")
                }
            }, 350L)
        }.onFailure {
            stopSelf()
        }
    }

    private fun handleSingleTap(character: CompanionCharacterView, tappedHead: Boolean) {
        if (tappedHead) {
            character.playHeadpat()
            speakBrief(HEADPAT_LINES.random())
        } else {
            character.playWave()
            speakBrief(WAVE_LINES.random())
        }
    }

    private fun handleDoubleTap(character: CompanionCharacterView) {
        when (comboIndex % 3) {
            0 -> {
                character.playCheer()
                speakBrief("Woo! Let's go!")
            }
            1 -> {
                character.playShrug()
                speakBrief("Hey, works for me!")
            }
            else -> {
                character.playTalk(2200L, haptic = true)
                speakBrief("Hold me to ask anything!")
            }
        }
        comboIndex++
    }

    private fun speakBrief(text: String) {
        val tv = speechView ?: return
        hideSpeechRunnable?.let { handler.removeCallbacks(it) }
        tv.text = text
        tv.visibility = View.VISIBLE
        tv.animate().cancel()
        tv.animate().alpha(1f).setDuration(150L).start()
        val hide = Runnable {
            tv.animate().alpha(0f).setDuration(260L).withEndAction {
                tv.visibility = View.INVISIBLE
            }.start()
        }
        hideSpeechRunnable = hide
        handler.postDelayed(hide, 2400L)
    }

    private fun snapToEdge(
        wm: WindowManager,
        view: View,
        params: WindowManager.LayoutParams,
        totalW: Int,
        marginPx: Int,
    ) {
        val screenW = resources.displayMetrics.widthPixels
        val targetX = if (params.x + totalW / 2 < screenW / 2) {
            marginPx
        } else {
            (screenW - totalW - marginPx).coerceAtLeast(marginPx)
        }
        val startX = params.x
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
            .putInt(KEY_X, targetX)
            .putInt(KEY_Y, params.y)
            .apply()
        if (startX == targetX) return
        ValueAnimator.ofInt(startX, targetX).apply {
            duration = 200L
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                params.x = anim.animatedValue as Int
                if (view.isAttachedToWindow) {
                    runCatching { wm.updateViewLayout(view, params) }
                }
            }
            start()
        }
    }

    private fun openQuickAssistant() {
        val intent = Intent(this, QuickAssistantActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        runCatching { startActivity(intent) }
    }

    private fun removeOverlay() {
        val view = rootView ?: return
        rootView = null
        speechView = null
        companionView = null
        layoutParams = null
        runCatching { windowManager?.removeViewImmediate(view) }
    }

    private fun dp(value: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP,
        value.toFloat(),
        resources.displayMetrics,
    ).toInt()

    companion object {
        private const val CHANNEL_ID = "eta_floating_bubble"
        private const val NOTIFICATION_ID = 4401
        private const val PREFS = "eta_companion_prefs"
        private const val KEY_SIZE = "overlay_size"
        private const val KEY_X = "overlay_x"
        private const val KEY_Y = "overlay_y"
        private const val SIZE_SMALL = 0
        private const val SIZE_MEDIUM = 1
        private const val SIZE_LARGE = 2

        const val ACTION_STOP = "io.github.mangi.eta.home.FLOATING_STOP"
        const val ACTION_CYCLE_SIZE = "io.github.mangi.eta.home.FLOATING_SIZE"
        const val ACTION_WAVE = "io.github.mangi.eta.home.FLOATING_WAVE"

        private val WAVE_LINES = listOf(
            "Hey! Need anything?",
            "Hi there!",
            "Right here!",
            "Hold me to ask!",
        )
        private val HEADPAT_LINES = listOf(
            "Hehe, stop it~",
            "Aww thanks!",
            "Careful with my cap!",
        )

        @Volatile
        var isRunning: Boolean = false
            private set

        fun start(context: Context) {
            val intent = Intent(context.applicationContext, FloatingAssistantService::class.java)
            ContextCompat.startForegroundService(context.applicationContext, intent)
        }

        fun stop(context: Context) {
            context.applicationContext.stopService(
                Intent(context.applicationContext, FloatingAssistantService::class.java),
            )
        }

        fun toggle(context: Context) {
            if (isRunning) stop(context) else start(context)
        }
    }
}
