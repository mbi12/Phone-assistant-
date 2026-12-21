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
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.ImageView
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import io.github.mangi.eta.R
import kotlin.math.abs

/**
 * Draggable, edge-snapping floating assistant orb (Android 10+ compatible).
 * Tapping opens QuickAssistantActivity right over the current screen.
 */
class FloatingAssistantService : Service() {

    private var windowManager: WindowManager? = null
    private var bubbleView: View? = null
    private var layoutParams: WindowManager.LayoutParams? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        ensureNotificationChannel()
        startForegroundSafe()
        showBubble()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (bubbleView == null) {
            showBubble()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        removeBubble()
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
        val existing = manager.getNotificationChannel(CHANNEL_ID)
        if (existing != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Floating assistant bubble",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Keeps the floating assistant orb available on your home screen."
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val immutable = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val askIntent = Intent(this, QuickAssistantActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val stopIntent = Intent(this, FloatingAssistantService::class.java)
            .setAction(ACTION_STOP)

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Assistant bubble is active")
            .setContentText("Tap the floating orb or tap here to ask anything.")
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(PendingIntent.getActivity(this, 1, askIntent, immutable))
            .addAction(
                0,
                "Hide",
                PendingIntent.getService(this, 2, stopIntent, immutable),
            )
            .build()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun showBubble() {
        if (bubbleView != null || !Settings.canDrawOverlays(this)) return
        val wm = getSystemService(WindowManager::class.java) ?: return
        windowManager = wm

        val sizePx = dp(56)
        val padPx = dp(14)
        val edgeMarginPx = dp(8)
        val dm = resources.displayMetrics

        val orb = ImageView(this).apply {
            setBackgroundResource(R.drawable.bg_assistant_orb)
            setImageResource(R.drawable.ic_assistant_sparkle)
            setPadding(padPx, padPx, padPx, padPx)
            elevation = dp(8).toFloat()
            contentDescription = "Open assistant"
        }

        val params = WindowManager.LayoutParams(
            sizePx,
            sizePx,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dm.widthPixels - sizePx - edgeMarginPx
            y = (dm.heightPixels * 0.42f).toInt()
        }

        val touchSlop = dp(10)
        var initialX = 0
        var initialY = 0
        var downRawX = 0f
        var downRawY = 0f
        var moved = false

        orb.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    downRawX = event.rawX
                    downRawY = event.rawY
                    moved = false
                    orb.animate().scaleX(0.92f).scaleY(0.92f).setDuration(90).start()
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (!moved && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                        moved = true
                    }
                    if (moved) {
                        val metrics = resources.displayMetrics
                        params.x = (initialX + dx.toInt())
                            .coerceIn(0, (metrics.widthPixels - sizePx).coerceAtLeast(0))
                        params.y = (initialY + dy.toInt())
                            .coerceIn(dp(24), (metrics.heightPixels - sizePx - dp(24)).coerceAtLeast(dp(24)))
                        runCatching { wm.updateViewLayout(orb, params) }
                    }
                    true
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    orb.animate().scaleX(1f).scaleY(1f).setDuration(110).start()
                    if (!moved && event.actionMasked == MotionEvent.ACTION_UP) {
                        openQuickAssistant()
                    } else {
                        snapToEdge(wm, orb, params, sizePx, edgeMarginPx)
                    }
                    true
                }

                else -> false
            }
        }

        runCatching {
            wm.addView(orb, params)
            bubbleView = orb
            layoutParams = params
        }.onFailure {
            stopSelf()
        }
    }

    private fun snapToEdge(
        wm: WindowManager,
        view: View,
        params: WindowManager.LayoutParams,
        sizePx: Int,
        marginPx: Int,
    ) {
        val screenW = resources.displayMetrics.widthPixels
        val targetX = if (params.x + sizePx / 2 < screenW / 2) {
            marginPx
        } else {
            (screenW - sizePx - marginPx).coerceAtLeast(marginPx)
        }
        val startX = params.x
        if (startX == targetX) return
        ValueAnimator.ofInt(startX, targetX).apply {
            duration = 180L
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

    private fun removeBubble() {
        val view = bubbleView ?: return
        bubbleView = null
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
        const val ACTION_STOP = "io.github.mangi.eta.home.FLOATING_STOP"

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
