package io.github.mangi.eta.home

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.AttributeSet
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.annotation.DrawableRes
import io.github.mangi.eta.R
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * Animated interactive companion character view.
 * Plays frame-based expressions (blink, wave swing, talk lip-sync, wink peace,
 * heart hands, thinking, signature pose) combined with continuous breathing motion,
 * spring bounces, tilt sway, and floating heart/sparkle particles.
 */
class CompanionCharacterView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : FrameLayout(context, attrs, defStyleAttr) {

    enum class Pose(@DrawableRes val resId: Int) {
        IDLE_OPEN(R.drawable.companion_idle_open),
        IDLE_BLINK(R.drawable.companion_idle_blink),
        TALK_OPEN(R.drawable.companion_talk_open),
        WAVE_OUT(R.drawable.companion_wave_1),
        WAVE_IN(R.drawable.companion_wave_in),
        PEACE_WINK(R.drawable.companion_peace_wink),
        THINKING(R.drawable.companion_thinking),
        HEART_HANDS(R.drawable.companion_heart_hands),
        SIG_POSE(R.drawable.companion_sig_pose),
    }

    private data class Particle(
        var x: Float,
        var y: Float,
        var vx: Float,
        var vy: Float,
        var size: Float,
        var life: Float,
        var maxLife: Float,
        var isHeart: Boolean,
        var color: Int,
        var phase: Float,
    )

    private val imageView = ImageView(context).apply {
        scaleType = ImageView.ScaleType.FIT_CENTER
        adjustViewBounds = true
        setImageResource(Pose.IDLE_OPEN.resId)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private val handler = Handler(Looper.getMainLooper())
    private val particles = mutableListOf<Particle>()
    private val particlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val heartPath = Path()

    private var currentPose: Pose = Pose.IDLE_OPEN
    private var isActionRunning = false
    private var isAttached = false
    private var breathAnimator: ValueAnimator? = null
    private var particleTickScheduled = false
    private var lastFrameTimeMs = 0L

    private val actionRunnables = mutableListOf<Runnable>()

    private val blinkRunnable = object : Runnable {
        override fun run() {
            if (!isAttached) return
            if (!isActionRunning && currentPose == Pose.IDLE_OPEN) {
                setPose(Pose.IDLE_BLINK)
                postDelayedSafe(135L) {
                    if (!isActionRunning && currentPose == Pose.IDLE_BLINK) {
                        setPose(Pose.IDLE_OPEN)
                    }
                }
            }
            scheduleNextBlink()
        }
    }

    private val particleTicker = object : Runnable {
        override fun run() {
            particleTickScheduled = false
            if (!isAttached || particles.isEmpty()) return
            val now = SystemClock.uptimeMillis()
            val dt = ((now - lastFrameTimeMs).coerceIn(8L, 48L)) / 1000f
            lastFrameTimeMs = now
            updateParticles(dt)
            invalidate()
            if (particles.isNotEmpty()) {
                particleTickScheduled = true
                handler.postDelayed(this, 16L)
            }
        }
    }

    init {
        setWillNotDraw(false)
        clipChildren = false
        clipToPadding = false
        val lp = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
        addView(imageView, lp)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        isAttached = true
        imageView.post {
            imageView.pivotX = imageView.width * 0.5f
            imageView.pivotY = imageView.height.toFloat()
        }
        startBreathing()
        scheduleNextBlink()
    }

    override fun onDetachedFromWindow() {
        isAttached = false
        cancelAction()
        handler.removeCallbacks(blinkRunnable)
        handler.removeCallbacks(particleTicker)
        particleTickScheduled = false
        breathAnimator?.cancel()
        breathAnimator = null
        particles.clear()
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        imageView.pivotX = w * 0.5f
        imageView.pivotY = h.toFloat()
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        if (particles.isEmpty()) return
        for (p in particles) {
            val alpha = ((1f - p.life / p.maxLife).coerceIn(0f, 1f) * 255).toInt()
            particlePaint.color = p.color
            particlePaint.alpha = alpha
            val drawX = p.x + sin((p.life * 6f + p.phase).toDouble()).toFloat() * (p.size * 0.45f)
            if (p.isHeart) {
                drawHeart(canvas, drawX, p.y, p.size)
            } else {
                drawSparkle(canvas, drawX, p.y, p.size)
            }
        }
    }

    fun getCurrentPose(): Pose = currentPose

    fun setDragTilt(angleDeg: Float) {
        imageView.rotation = angleDeg.coerceIn(-16f, 16f)
    }

    fun resetTiltAnimated() {
        imageView.animate().rotation(0f).setDuration(240L).setInterpolator(OvershootInterpolator(1.6f)).start()
    }

    fun playWave(haptic: Boolean = true) {
        cancelAction()
        isActionRunning = true
        if (haptic) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        spawnBurst(isHeart = false, count = 5, yRatio = 0.25f)
        bounce(scaleX = 1.04f, scaleY = 0.96f, jumpDp = -10f)

        val sequence = listOf(
            0L to Pose.WAVE_OUT,
            210L to Pose.WAVE_IN,
            420L to Pose.WAVE_OUT,
            630L to Pose.WAVE_IN,
            840L to Pose.WAVE_OUT,
            1050L to Pose.WAVE_IN,
            1280L to Pose.WAVE_OUT,
        )
        sequence.forEachIndexed { idx, (delay, pose) ->
            scheduleAction(delay) {
                setPose(pose)
                val targetRot = if (idx % 2 == 0) 2.6f else -2.2f
                imageView.animate().rotation(targetRot).setDuration(190L).start()
            }
        }
        scheduleAction(1680L) {
            imageView.animate().rotation(0f).setDuration(220L).start()
            returnToIdle()
        }
    }

    fun playPeaceWink(haptic: Boolean = true) {
        cancelAction()
        isActionRunning = true
        if (haptic) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        setPose(Pose.PEACE_WINK)
        spawnBurst(isHeart = false, count = 7, yRatio = 0.22f)
        bounce(scaleX = 0.96f, scaleY = 1.05f, jumpDp = -12f)
        imageView.animate().rotation(-3.5f).setDuration(200L).setInterpolator(OvershootInterpolator(1.8f)).start()
        scheduleAction(2000L) {
            imageView.animate().rotation(0f).setDuration(250L).start()
            returnToIdle()
        }
    }

    fun playHeart(haptic: Boolean = true) {
        cancelAction()
        isActionRunning = true
        if (haptic) performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        setPose(Pose.HEART_HANDS)
        spawnBurst(isHeart = true, count = 9, yRatio = 0.36f)
        bounce(scaleX = 1.05f, scaleY = 1.05f, jumpDp = -8f)
        scheduleAction(650L) {
            spawnBurst(isHeart = true, count = 5, yRatio = 0.28f)
        }
        scheduleAction(2200L) {
            returnToIdle()
        }
    }

    fun playSignaturePose(haptic: Boolean = true) {
        cancelAction()
        isActionRunning = true
        if (haptic) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        setPose(Pose.SIG_POSE)
        spawnBurst(isHeart = false, count = 6, yRatio = 0.28f)
        bounce(scaleX = 1.04f, scaleY = 0.97f, jumpDp = -9f)
        imageView.animate().rotation(2.2f).setDuration(220L).start()
        scheduleAction(2150L) {
            imageView.animate().rotation(0f).setDuration(240L).start()
            returnToIdle()
        }
    }

    fun playThinking(holdMs: Long = 2200L, haptic: Boolean = true) {
        cancelAction()
        isActionRunning = true
        if (haptic) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        setPose(Pose.THINKING)
        imageView.animate().rotation(3.2f).setDuration(240L).setInterpolator(DecelerateInterpolator()).start()
        if (holdMs > 0L) {
            scheduleAction(holdMs) {
                imageView.animate().rotation(0f).setDuration(240L).start()
                returnToIdle()
            }
        }
    }

    fun playTalk(durationMs: Long = 1600L, haptic: Boolean = false) {
        cancelAction()
        isActionRunning = true
        if (haptic) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        var t = 0L
        var open = true
        while (t < durationMs) {
            val useOpen = open
            scheduleAction(t) {
                setPose(if (useOpen) Pose.TALK_OPEN else Pose.IDLE_OPEN)
                imageView.animate()
                    .translationY(if (useOpen) -dp(3f) else 0f)
                    .setDuration(110L)
                    .start()
            }
            open = !open
            t += if (useOpen) 165L else 125L
        }
        scheduleAction(durationMs + 40L) {
            imageView.animate().translationY(0f).setDuration(150L).start()
            returnToIdle()
        }
    }

    fun playHeadpat(haptic: Boolean = true) {
        cancelAction()
        isActionRunning = true
        if (haptic) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        setPose(Pose.IDLE_BLINK)
        spawnBurst(isHeart = true, count = 6, yRatio = 0.14f)
        ObjectAnimator.ofFloat(imageView, "rotation", 0f, -4f, 4f, -2.5f, 2f, 0f).apply {
            duration = 680L
            start()
        }
        bounce(scaleX = 1.05f, scaleY = 0.94f, jumpDp = 4f)
        scheduleAction(900L) {
            setPose(Pose.HEART_HANDS)
            spawnBurst(isHeart = true, count = 4, yRatio = 0.30f)
        }
        scheduleAction(2000L) {
            returnToIdle()
        }
    }

    fun playJumpWave() {
        cancelAction()
        isActionRunning = true
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        spawnBurst(isHeart = false, count = 8, yRatio = 0.2f)
        ObjectAnimator.ofPropertyValuesHolder(
            imageView,
            PropertyValuesHolder.ofFloat("translationY", 0f, -dp(26f), dp(4f), -dp(8f), 0f),
            PropertyValuesHolder.ofFloat("scaleY", 1f, 1.07f, 0.93f, 1.02f, 1f),
            PropertyValuesHolder.ofFloat("scaleX", 1f, 0.95f, 1.06f, 0.99f, 1f),
        ).apply {
            duration = 650L
            start()
        }
        setPose(Pose.WAVE_OUT)
        scheduleAction(220L) { setPose(Pose.WAVE_IN) }
        scheduleAction(440L) { setPose(Pose.WAVE_OUT) }
        scheduleAction(660L) { setPose(Pose.PEACE_WINK) }
        scheduleAction(1850L) { returnToIdle() }
    }

    fun spawnHeartBurst(yRatio: Float = 0.16f) {
        spawnBurst(isHeart = true, count = 5, yRatio = yRatio)
    }

    private fun setPose(pose: Pose) {
        if (currentPose == pose) return
        currentPose = pose
        imageView.setImageResource(pose.resId)
    }

    private fun returnToIdle() {
        isActionRunning = false
        setPose(Pose.IDLE_OPEN)
    }

    private fun cancelAction() {
        actionRunnables.forEach { handler.removeCallbacks(it) }
        actionRunnables.clear()
        isActionRunning = false
    }

    private fun scheduleAction(delayMs: Long, block: () -> Unit) {
        val r = Runnable {
            if (isAttached) block()
        }
        actionRunnables.add(r)
        handler.postDelayed(r, delayMs)
    }

    private fun postDelayedSafe(delayMs: Long, block: () -> Unit) {
        handler.postDelayed({ if (isAttached) block() }, delayMs)
    }

    private fun scheduleNextBlink() {
        handler.removeCallbacks(blinkRunnable)
        val delay = Random.nextLong(2900L, 5200L)
        handler.postDelayed(blinkRunnable, delay)
    }

    private fun startBreathing() {
        breathAnimator?.cancel()
        breathAnimator = ValueAnimator.ofFloat(0f, (Math.PI * 2).toFloat()).apply {
            duration = 3400L
            repeatCount = ValueAnimator.INFINITE
            addUpdateListener { anim ->
                if (!isAttached) return@addUpdateListener
                val theta = anim.animatedValue as Float
                val s = sin(theta.toDouble()).toFloat()
                if (!isActionRunning) {
                    imageView.scaleY = 1f + s * 0.015f
                    imageView.scaleX = 1f - s * 0.006f
                    imageView.translationY = -s * dp(2.2f)
                }
            }
            start()
        }
    }

    private fun bounce(scaleX: Float, scaleY: Float, jumpDp: Float) {
        imageView.animate().cancel()
        imageView.animate()
            .scaleX(scaleX)
            .scaleY(scaleY)
            .translationY(dp(jumpDp))
            .setDuration(120L)
            .setListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    imageView.animate()
                        .setListener(null)
                        .scaleX(1f)
                        .scaleY(1f)
                        .translationY(0f)
                        .setDuration(320L)
                        .setInterpolator(OvershootInterpolator(2.1f))
                        .start()
                }
            })
            .start()
    }

    private fun spawnBurst(isHeart: Boolean, count: Int, yRatio: Float) {
        if (width <= 0 || height <= 0) return
        val heartColors = intArrayOf(
            Color.parseColor("#FF6FA9"),
            Color.parseColor("#FF9EC7"),
            Color.parseColor("#FF4F8B"),
        )
        val sparkleColors = intArrayOf(
            Color.parseColor("#FFE066"),
            Color.parseColor("#FFC4E1"),
            Color.parseColor("#FFFFFF"),
            Color.parseColor("#A78BFA"),
        )
        repeat(count) {
            val spreadX = (Random.nextFloat() - 0.5f) * width * 0.55f
            val baseX = width * 0.5f + spreadX
            val baseY = height * yRatio + (Random.nextFloat() - 0.5f) * height * 0.10f
            val speedY = -(dp(42f) + Random.nextFloat() * dp(46f))
            val speedX = (Random.nextFloat() - 0.5f) * dp(28f)
            val size = if (isHeart) dp(7f) + Random.nextFloat() * dp(6f) else dp(5f) + Random.nextFloat() * dp(6f)
            val color = if (isHeart) heartColors[Random.nextInt(heartColors.size)] else sparkleColors[Random.nextInt(sparkleColors.size)]
            particles.add(
                Particle(
                    x = baseX,
                    y = baseY,
                    vx = speedX,
                    vy = speedY,
                    size = size,
                    life = 0f,
                    maxLife = 0.85f + Random.nextFloat() * 0.55f,
                    isHeart = isHeart,
                    color = color,
                    phase = Random.nextFloat() * 6.28f,
                ),
            )
        }
        if (!particleTickScheduled) {
            lastFrameTimeMs = SystemClock.uptimeMillis()
            particleTickScheduled = true
            handler.post(particleTicker)
        }
        invalidate()
    }

    private fun updateParticles(dt: Float) {
        val it = particles.iterator()
        while (it.hasNext()) {
            val p = it.next()
            p.life += dt
            if (p.life >= p.maxLife) {
                it.remove()
            } else {
                p.x += p.vx * dt
                p.y += p.vy * dt
                p.vy *= 0.985f
            }
        }
    }

    private fun drawHeart(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        heartPath.reset()
        heartPath.moveTo(cx, cy + r * 0.65f)
        heartPath.cubicTo(cx - r * 1.15f, cy - r * 0.05f, cx - r * 0.9f, cy - r * 1.05f, cx, cy - r * 0.35f)
        heartPath.cubicTo(cx + r * 0.9f, cy - r * 1.05f, cx + r * 1.15f, cy - r * 0.05f, cx, cy + r * 0.65f)
        heartPath.close()
        canvas.drawPath(heartPath, particlePaint)
    }

    private fun drawSparkle(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        heartPath.reset()
        val inner = r * 0.28f
        for (i in 0 until 8) {
            val angle = i * Math.PI / 4.0
            val rad = if (i % 2 == 0) r else inner
            val px = cx + (cos(angle) * rad).toFloat()
            val py = cy + (sin(angle) * rad).toFloat()
            if (i == 0) heartPath.moveTo(px, py) else heartPath.lineTo(px, py)
        }
        heartPath.close()
        canvas.drawPath(heartPath, particlePaint)
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density
}
