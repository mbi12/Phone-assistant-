package io.github.mangi.eta.home

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.Choreographer
import android.view.HapticFeedbackConstants
import android.view.View
import io.github.mangi.eta.R
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Hardware-accelerated 60 FPS 2D bone-rigged companion view ported directly from
 * companion-rigged.html.
 *
 * All joints (hips, torso, neck/head, L/R shoulder, elbow, wrist) rotate continuously
 * with damped spring physics and zero double-arm crossfade ghosting. Supports
 * real-time 2-bone Inverse Kinematics so users can grab and wave either hand directly.
 */
class CompanionCharacterView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr), Choreographer.FrameCallback {

    enum class Action {
        IDLE, WAVE, CHEER, SHRUG, TALK, THINK, HEADPAT
    }

    enum class HeadFace {
        OPEN, BLINK_HALF, BLINK_CLOSED, TALK_HALF, TALK_OPEN
    }

    private class Spring(
        var v: Float,
        var target: Float = v,
        var k: Float = 120f,
        var d: Float = 14f,
    ) {
        var vel: Float = 0f

        fun step(dt: Float): Float {
            val a = (target - v) * k
            vel = (vel + a * dt) * exp((-d * dt).toDouble()).toFloat()
            v += vel * dt
            return v
        }

        fun impulse(dv: Float) {
            vel += dv
        }
    }

    private class Particle(
        var x: Float,
        var y: Float,
        var vx: Float,
        var vy: Float,
        var size: Float,
        var life: Float,
        var maxLife: Float,
        var phase: Float,
        var isHeart: Boolean,
        var color: Int,
    )

    // Exact pivot coordinates in 480x640 rig space (identical to companion-rigged.html)
    private val rigW = 480f
    private val rigH = 640f
    private val hipX = 238f
    private val hipY = 585f
    private val neckX = 232f
    private val neckY = 196f

    private val rShX = 336f
    private val rShY = 294f
    private val rElX = 362f
    private val rElY = 407f
    private val rWrX = 412f
    private val rWrY = 535f

    private val lShX = 120f
    private val lShY = 296f
    private val lElX = 106f
    private val lElY = 407f
    private val lWrX = 69f
    private val lWrY = 535f

    private val rL1 = hypot((rElX - rShX).toDouble(), (rElY - rShY).toDouble()).toFloat()
    private val rL2 = hypot((rWrX - rElX).toDouble(), (rWrY - rElY).toDouble()).toFloat()
    private val lL1 = hypot((lElX - lShX).toDouble(), (lElY - lShY).toDouble()).toFloat()
    private val lL2 = hypot((lWrX - lElX).toDouble(), (lWrY - lElY).toDouble()).toFloat()

    private val rRestU = atan2((rElY - rShY).toDouble(), (rElX - rShX).toDouble()).toFloat()
    private val rRestF = atan2((rWrY - rElY).toDouble(), (rWrX - rElX).toDouble()).toFloat()
    private val lRestU = atan2((lElY - lShY).toDouble(), (lElX - lShX).toDouble()).toFloat()
    private val lRestF = atan2((lWrY - lElY).toDouble(), (lWrX - lElX).toDouble()).toFloat()

    // Decoded bitmaps (all 480x640, loaded once with scaled=false for exact coordinate alignment)
    private val opts = BitmapFactory.Options().apply { inScaled = false }
    private var torsoBmp: Bitmap? = null
    private var headOpenBmp: Bitmap? = null
    private var headBlinkHalfBmp: Bitmap? = null
    private var headBlinkClosedBmp: Bitmap? = null
    private var headTalkHalfBmp: Bitmap? = null
    private var headTalkOpenBmp: Bitmap? = null
    private var rUpperBmp: Bitmap? = null
    private var rForeBmp: Bitmap? = null
    private var rHandBmp: Bitmap? = null
    private var lUpperBmp: Bitmap? = null
    private var lForeBmp: Bitmap? = null
    private var lHandBmp: Bitmap? = null

    private val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val skinPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E47F39")
        style = Paint.Style.FILL
    }
    private val boneLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#00FFCC")
        strokeWidth = 3f
        style = Paint.Style.STROKE
    }
    private val boneDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val particlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val particlePath = Path()

    // Damped springs
    private val bodyX = Spring(0f, k = 48f, d = 9f)
    private val bodyY = Spring(0f, k = 120f, d = 14f)
    private val bodyRot = Spring(0f, k = 52f, d = 10f)
    private val headRot = Spring(0f, k = 62f, d = 10f)
    private val headY = Spring(0f, k = 110f, d = 13f)
    private val scaleY = Spring(1f, k = 180f, d = 15f)
    private val scaleX = Spring(1f, k = 180f, d = 15f)
    private val rUpper = Spring(0.18f, k = 95f, d = 11f)
    private val rFore = Spring(-0.08f, k = 105f, d = 11f)
    private val rHand = Spring(0f, k = 85f, d = 9f)
    private val lUpper = Spring(-0.18f, k = 95f, d = 11f)
    private val lFore = Spring(0.08f, k = 105f, d = 11f)
    private val lHand = Spring(0f, k = 85f, d = 9f)
    private val gazeX = Spring(0f, k = 38f, d = 9f)
    private val gazeY = Spring(0f, k = 38f, d = 9f)

    private var currentAction = Action.IDLE
    private var headFace = HeadFace.OPEN
    private var actTime = 0f
    private var actDur = 0f
    private var clock = 0f
    private var lastFrameNanos = 0L
    private var isAttached = false
    private var frameLoopActive = false

    private var blinkTimer = 2.6f
    private var blinkElapsed = -1f

    // Direct 2-bone IK hand dragging
    private var draggingSide: Char? = null // 'r' or 'l'
    private var dragTargetX = 0f
    private var dragTargetY = 0f

    // Last rendered view->rig transform and hand centers in view px
    private var curScale = 1f
    private var curTx = 0f
    private var curTy = 0f
    private var rHandViewX = 0f
    private var rHandViewY = 0f
    private var lHandViewX = 0f
    private var lHandViewY = 0f

    private var showBones = false
    private val particles = mutableListOf<Particle>()

    init {
        loadBitmaps()
    }

    private fun loadBitmaps() {
        val r = resources
        torsoBmp = BitmapFactory.decodeResource(r, R.drawable.rig_torso_body, opts)
        headOpenBmp = BitmapFactory.decodeResource(r, R.drawable.rig_head_idle_open, opts)
        headBlinkHalfBmp = BitmapFactory.decodeResource(r, R.drawable.rig_head_blink_half, opts)
        headBlinkClosedBmp = BitmapFactory.decodeResource(r, R.drawable.rig_head_idle_blink, opts)
        headTalkHalfBmp = BitmapFactory.decodeResource(r, R.drawable.rig_head_talk_half, opts)
        headTalkOpenBmp = BitmapFactory.decodeResource(r, R.drawable.rig_head_talk_open, opts)
        rUpperBmp = BitmapFactory.decodeResource(r, R.drawable.rig_r_upper, opts)
        rForeBmp = BitmapFactory.decodeResource(r, R.drawable.rig_r_fore, opts)
        rHandBmp = BitmapFactory.decodeResource(r, R.drawable.rig_r_hand, opts)
        lUpperBmp = BitmapFactory.decodeResource(r, R.drawable.rig_l_upper, opts)
        lForeBmp = BitmapFactory.decodeResource(r, R.drawable.rig_l_fore, opts)
        lHandBmp = BitmapFactory.decodeResource(r, R.drawable.rig_l_hand, opts)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        isAttached = true
        lastFrameNanos = 0L
        startFrameLoop()
    }

    override fun onDetachedFromWindow() {
        isAttached = false
        stopFrameLoop()
        particles.clear()
        super.onDetachedFromWindow()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE && isAttached) {
            lastFrameNanos = 0L
            startFrameLoop()
        } else {
            stopFrameLoop()
        }
    }

    private fun startFrameLoop() {
        if (!frameLoopActive) {
            frameLoopActive = true
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    private fun stopFrameLoop() {
        if (frameLoopActive) {
            frameLoopActive = false
            Choreographer.getInstance().removeFrameCallback(this)
        }
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!frameLoopActive || !isAttached) return
        val dt = if (lastFrameNanos == 0L) {
            1f / 60f
        } else {
            ((frameTimeNanos - lastFrameNanos) / 1_000_000_000.0).toFloat().coerceIn(0.001f, 0.05f)
        }
        lastFrameNanos = frameTimeNanos
        clock += dt
        updateChoreography(clock, dt)
        stepSprings(dt)
        updateParticles(dt)
        invalidate()
        Choreographer.getInstance().postFrameCallback(this)
    }

    fun getCurrentAction(): Action = currentAction

    fun setShowBones(show: Boolean) {
        showBones = show
        invalidate()
    }

    fun isShowingBones(): Boolean = showBones

    fun setGaze(nx: Float, ny: Float) {
        gazeX.target = nx.coerceIn(-1f, 1f)
        gazeY.target = ny.coerceIn(-1f, 1f)
    }

    fun isDraggingHand(): Boolean = draggingSide != null

    /**
     * Checks if the touch point (in this View's local pixels) is close enough to either hand
     * to grab and drag her arm directly using real-time 2-bone IK.
     */
    fun tryGrabHand(localX: Float, localY: Float, radiusDp: Float = 44f): Boolean {
        val radiusPx = radiusDp * resources.displayMetrics.density
        val dr = hypot((localX - rHandViewX).toDouble(), (localY - rHandViewY).toDouble()).toFloat()
        val dl = hypot((localX - lHandViewX).toDouble(), (localY - lHandViewY).toDouble()).toFloat()
        val best = min(dr, dl)
        if (best <= radiusPx) {
            draggingSide = if (dr <= dl) 'r' else 'l'
            dragHandTo(localX, localY)
            currentAction = Action.IDLE
            headFace = HeadFace.OPEN
            blinkElapsed = -1f
            performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            return true
        }
        return false
    }

    fun dragHandTo(localX: Float, localY: Float) {
        if (curScale <= 0f) return
        dragTargetX = (localX - curTx) / curScale
        dragTargetY = (localY - curTy) / curScale
    }

    fun releaseHand() {
        draggingSide = null
    }

    fun isHeadZone(localY: Float): Boolean {
        if (curScale <= 0f) return localY < height * 0.34f
        val rigLocalY = (localY - curTy) / curScale
        return rigLocalY < 230f
    }

    fun playWave(haptic: Boolean = true) {
        startAction(Action.WAVE, 3.2f, haptic)
        burst(isHeart = false, count = 5, xNorm = 0.78f, yNorm = 0.25f)
    }

    fun playCheer(haptic: Boolean = true) {
        startAction(Action.CHEER, 2.6f, haptic)
        burst(isHeart = false, count = 10, xNorm = 0.50f, yNorm = 0.16f)
        bodyY.impulse(-160f)
        scaleY.impulse(0.9f)
        scaleX.impulse(-0.6f)
    }

    fun playShrug(haptic: Boolean = true) {
        startAction(Action.SHRUG, 2.2f, haptic)
    }

    fun playTalk(durationMs: Long = 2600L, haptic: Boolean = false) {
        startAction(Action.TALK, (durationMs / 1000f).coerceAtLeast(0.6f), haptic)
    }

    fun playThinking(holdMs: Long = 2600L, haptic: Boolean = true) {
        startAction(Action.THINK, if (holdMs <= 0L) 0f else holdMs / 1000f, haptic)
    }

    fun playHeadpat(haptic: Boolean = true) {
        startAction(Action.HEADPAT, 2.3f, haptic)
        burst(isHeart = true, count = 8, xNorm = 0.50f, yNorm = 0.16f)
        scaleY.impulse(-0.6f)
        scaleX.impulse(0.45f)
    }

    fun playRelax() {
        currentAction = Action.IDLE
        actTime = 0f
        actDur = 0f
        headFace = HeadFace.OPEN
        blinkElapsed = -1f
    }

    fun spawnHeartBurst() {
        burst(isHeart = true, count = 6, xNorm = 0.50f, yNorm = 0.16f)
    }

    private fun startAction(action: Action, durationSec: Float, haptic: Boolean) {
        currentAction = action
        actTime = 0f
        actDur = durationSec
        blinkElapsed = -1f
        if (action != Action.HEADPAT) {
            headFace = HeadFace.OPEN
        }
        if (haptic) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
    }

    private fun updateChoreography(t: Float, dt: Float) {
        val breathe = sin((t * 1.85f).toDouble()).toFloat()
        val sway = sin((t * 0.92f).toDouble()).toFloat()
        val gx = gazeX.v
        val gy = gazeY.v

        // Base organic contrapposto idle
        var bx = sway * 4.5f + gx * 9f
        var by = -breathe * 3.0f + gy * 3f
        var br = sway * 0.022f + gx * 0.045f
        var hr = sin((t * 0.92f - 0.5f).toDouble()).toFloat() * 0.032f + gx * 0.11f
        var hy = -breathe * 1.8f + gy * 4f

        var rU = 0.19f + sin((t * 1.85f - 0.4f).toDouble()).toFloat() * 0.028f - br * 0.6f
        var rF = -0.11f + sin((t * 1.85f - 0.8f).toDouble()).toFloat() * 0.035f
        var rH = sin((t * 1.85f - 1.2f).toDouble()).toFloat() * 0.06f
        var lU = -0.19f - sin((t * 1.85f - 0.4f).toDouble()).toFloat() * 0.028f - br * 0.6f
        var lF = 0.11f - sin((t * 1.85f - 0.8f).toDouble()).toFloat() * 0.035f
        var lH = -sin((t * 1.85f - 1.2f).toDouble()).toFloat() * 0.06f

        when (currentAction) {
            Action.WAVE -> {
                val p = actTime
                val raise = when {
                    p < 0.45f -> smooth01(p / 0.45f)
                    p > 2.55f -> 1f - smooth01((p - 2.55f) / 0.65f)
                    else -> 1f
                }
                val osc = if (p in 0.35f..2.65f) sin(((p - 0.35f) * 9.5f).toDouble()).toFloat() * raise else 0f
                val lag = if (p in 0.35f..2.65f) sin(((p - 0.35f) * 9.5f - 0.85f).toDouble()).toFloat() * raise else 0f
                rU = lerp(rU, -1.52f + osc * 0.06f, raise)
                rF = lerp(rF, -1.32f + osc * 0.34f, raise)
                rH = lerp(rH, -0.05f + lag * 0.36f, raise)
                lU = lerp(lU, 0.14f, raise)
                lF = lerp(lF, -0.35f, raise)
                hr += raise * (-0.08f + osc * 0.03f)
                br += raise * -0.035f
                bx += raise * -6f
            }

            Action.CHEER -> {
                val p = actTime
                val env = when {
                    p < 0.35f -> smooth01(p / 0.35f)
                    p > 2.0f -> 1f - smooth01((p - 2.0f) / 0.6f)
                    else -> 1f
                }
                val vib = sin((p * 11f).toDouble()).toFloat() * env
                rU = lerp(rU, -2.05f + vib * 0.09f, env)
                rF = lerp(rF, -0.38f - vib * 0.12f, env)
                rH = vib * 0.25f
                lU = lerp(lU, 2.05f - vib * 0.09f, env)
                lF = lerp(lF, 0.38f + vib * 0.12f, env)
                lH = -vib * 0.25f
                by += -abs(sin((p * 5.8f).toDouble()).toFloat()) * 12f * env
                hr += sin((p * 5.5f).toDouble()).toFloat() * 0.06f * env
            }

            Action.SHRUG -> {
                val p = actTime
                val env = when {
                    p < 0.32f -> smooth01(p / 0.32f)
                    p > 1.65f -> 1f - smooth01((p - 1.65f) / 0.55f)
                    else -> 1f
                }
                rU = lerp(rU, -0.45f, env)
                rF = lerp(rF, -1.65f, env)
                rH = lerp(rH, 0.38f, env)
                lU = lerp(lU, 0.45f, env)
                lF = lerp(lF, 1.65f, env)
                lH = lerp(lH, -0.38f, env)
                by += -8f * env
                hr += 0.11f * env
                br += 0.03f * env
            }

            Action.TALK -> {
                val p = actTime
                val endFade = if (actDur > 0.5f) actDur - 0.45f else 0.1f
                val env = when {
                    p < 0.25f -> smooth01(p / 0.25f)
                    actDur > 0f && p > endFade -> 1f - smooth01((p - endFade) / 0.45f)
                    else -> 1f
                }
                val g1 = sin((p * 4.4f).toDouble()).toFloat() * env
                val g2 = sin((p * 3.1f + 1.1f).toDouble()).toFloat() * env
                rU = lerp(rU, -0.32f + g1 * 0.12f, env)
                rF = lerp(rF, -1.42f + g1 * 0.26f, env)
                rH = g1 * 0.22f
                lU = lerp(lU, 0.22f + g2 * 0.08f, env)
                lF = lerp(lF, 0.95f + g2 * 0.22f, env)
                lH = -g2 * 0.18f
                hr += sin((p * 3.6f).toDouble()).toFloat() * 0.065f * env
                hy += abs(sin((p * 5.2f).toDouble()).toFloat()) * 2.5f * env
                val mouth = sin((p * 14.5f).toDouble()).toFloat() + sin((p * 9.3f).toDouble()).toFloat() * 0.5f
                headFace = when {
                    mouth > 0.45f -> HeadFace.TALK_OPEN
                    mouth > -0.25f -> HeadFace.TALK_HALF
                    else -> HeadFace.OPEN
                }
            }

            Action.THINK -> {
                val p = actTime
                val env = when {
                    p < 0.45f -> smooth01(p / 0.45f)
                    actDur > 0f && p > actDur - 0.6f -> 1f - smooth01((p - (actDur - 0.6f)) / 0.6f)
                    else -> 1f
                }
                rU = lerp(rU, -0.78f, env)
                rF = lerp(rF, -2.02f, env)
                rH = lerp(rH, 0.28f, env)
                lU = lerp(lU, 0.12f, env)
                lF = lerp(lF, 0.25f, env)
                hr += 0.13f * env + sin((p * 2.1f).toDouble()).toFloat() * 0.025f * env
                br += 0.04f * env
            }

            Action.HEADPAT -> {
                val p = actTime
                val env = when {
                    p < 0.22f -> smooth01(p / 0.22f)
                    p > 1.75f -> 1f - smooth01((p - 1.75f) / 0.55f)
                    else -> 1f
                }
                val swayHead = sin((p * 8.5f).toDouble()).toFloat() * exp((-p * 0.9f).toDouble()).toFloat()
                hr += swayHead * 0.16f
                hy += 6f * env
                by += 4f * env
                br += swayHead * 0.045f
                rU = lerp(rU, -0.02f, env)
                rF = lerp(rF, -0.45f, env)
                lU = lerp(lU, 0.02f, env)
                lF = lerp(lF, 0.45f, env)
                headFace = when {
                    p < 0.08f -> HeadFace.BLINK_HALF
                    p < 1.85f -> HeadFace.BLINK_CLOSED
                    p < 1.98f -> HeadFace.BLINK_HALF
                    else -> HeadFace.OPEN
                }
            }

            Action.IDLE -> Unit
        }

        // Real-time 2-bone IK override when dragging either hand!
        val side = draggingSide
        if (side == 'r') {
            val (u, f) = solveArmIK('r', dragTargetX, dragTargetY)
            rU = u
            rF = f
            rH = sin((t * 6f).toDouble()).toFloat() * 0.08f
            hr += 0.06f
        } else if (side == 'l') {
            val (u, f) = solveArmIK('l', dragTargetX, dragTargetY)
            lU = u
            lF = f
            lH = -sin((t * 6f).toDouble()).toFloat() * 0.08f
            hr -= 0.06f
        }

        bodyX.target = bx
        bodyY.target = by
        bodyRot.target = br
        headRot.target = hr
        headY.target = hy
        rUpper.target = rU
        rFore.target = rF
        rHand.target = rH
        lUpper.target = lU
        lFore.target = lF
        lHand.target = lH

        if (currentAction != Action.IDLE) {
            actTime += dt
            if (actDur > 0f && actTime >= actDur) {
                currentAction = Action.IDLE
                headFace = HeadFace.OPEN
            }
        } else {
            // Smooth 4-stage natural blink loop
            if (blinkElapsed >= 0f) {
                blinkElapsed += dt
                headFace = when {
                    blinkElapsed < 0.055f -> HeadFace.BLINK_HALF
                    blinkElapsed < 0.155f -> HeadFace.BLINK_CLOSED
                    blinkElapsed < 0.215f -> HeadFace.BLINK_HALF
                    else -> {
                        blinkElapsed = -1f
                        HeadFace.OPEN
                    }
                }
            } else {
                blinkTimer -= dt
                if (blinkTimer <= 0f) {
                    blinkElapsed = 0f
                    blinkTimer = 2.6f + Random.nextFloat() * 2.5f
                }
            }
        }
    }

    private fun solveArmIK(side: Char, targetX: Float, targetY: Float): Pair<Float, Float> {
        val shX = if (side == 'r') rShX else lShX
        val shY = if (side == 'r') rShY else lShY
        val len1 = if (side == 'r') rL1 else lL1
        val len2 = if (side == 'r') rL2 else lL2
        val restU = if (side == 'r') rRestU else lRestU
        val restF = if (side == 'r') rRestF else lRestF

        val dx = targetX - shX
        val dy = targetY - shY
        val dist = hypot(dx.toDouble(), dy.toDouble()).toFloat().coerceIn(24f, len1 + len2 - 2f)
        val baseAngle = atan2(dy.toDouble(), dx.toDouble()).toFloat()
        val cosA = ((len1 * len1 + dist * dist - len2 * len2) / (2f * len1 * dist)).coerceIn(-1f, 1f)
        val angleA = acos(cosA.toDouble()).toFloat()
        val bendDir = if (side == 'r') 1f else -1f
        val upperAbs = baseAngle + bendDir * angleA
        val cosB = ((len1 * len1 + len2 * len2 - dist * dist) / (2f * len1 * len2)).coerceIn(-1f, 1f)
        val elbowBend = -bendDir * (PI.toFloat() - acos(cosB.toDouble()).toFloat())
        val foreAbs = upperAbs + elbowBend

        return wrapAngle(upperAbs - restU) to wrapAngle((foreAbs - upperAbs) - (restF - restU))
    }

    private fun wrapAngle(angle: Float): Float {
        var a = angle
        val twoPi = (PI * 2.0).toFloat()
        while (a > PI.toFloat()) a -= twoPi
        while (a < -PI.toFloat()) a += twoPi
        return a
    }

    private fun stepSprings(dt: Float) {
        bodyX.step(dt)
        bodyY.step(dt)
        bodyRot.step(dt)
        headRot.step(dt)
        headY.step(dt)
        scaleY.step(dt)
        scaleX.step(dt)
        rUpper.step(dt)
        rFore.step(dt)
        rHand.step(dt)
        lUpper.step(dt)
        lFore.step(dt)
        lHand.step(dt)
        gazeX.step(dt)
        gazeY.step(dt)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        // Generous margin so raised waving/cheering arms never clip!
        val scale = min(h / 710f, w / 540f)
        val tx = w * 0.5f - hipX * scale
        val ty = h - (rigH - 12f) * scale
        curScale = scale
        curTx = tx
        curTy = ty

        val deg = (180.0 / PI).toFloat()

        canvas.save()
        canvas.translate(tx, ty)
        canvas.scale(scale, scale)

        // Hip contrapposto & subtle breathing
        canvas.translate(hipX + bodyX.v, hipY + bodyY.v)
        canvas.rotate(bodyRot.v * deg)
        canvas.scale(scaleX.v, scaleY.v)
        canvas.translate(-hipX, -hipY)

        // Layer 1: Upper arms BEHIND white t-shirt sleeves (seamless cuffs!)
        drawArmUpper(canvas, 'r', rUpper.v, deg)
        drawArmUpper(canvas, 'l', lUpper.v, deg)

        // Layer 2: Torso & sweatpants
        torsoBmp?.let { canvas.drawBitmap(it, 0f, 0f, bmpPaint) }

        // Layer 3: Forearms + hands IN FRONT with rounded skin joint caps
        drawArmForeAndHand(canvas, 'r', rUpper.v, rFore.v, rHand.v, deg)
        drawArmForeAndHand(canvas, 'l', lUpper.v, lFore.v, lHand.v, deg)

        // Layer 4: Head pivoting cleanly around real neck joint
        canvas.save()
        canvas.translate(neckX, neckY + headY.v)
        canvas.rotate(headRot.v * deg)
        val headBmp = when (headFace) {
            HeadFace.BLINK_HALF -> headBlinkHalfBmp
            HeadFace.BLINK_CLOSED -> headBlinkClosedBmp
            HeadFace.TALK_HALF -> headTalkHalfBmp
            HeadFace.TALK_OPEN -> headTalkOpenBmp
            HeadFace.OPEN -> headOpenBmp
        } ?: headOpenBmp
        headBmp?.let { canvas.drawBitmap(it, -neckX, -neckY, bmpPaint) }
        if (showBones) {
            boneLinePaint.color = Color.parseColor("#FF66AA")
            canvas.drawLine(0f, 0f, 0f, -100f, boneLinePaint)
            boneDotPaint.color = Color.parseColor("#FF66AA")
            canvas.drawCircle(0f, 0f, 7f, boneDotPaint)
        }
        canvas.restore()

        // Particles in rig space
        drawParticles(canvas)

        canvas.restore()
    }

    private fun drawArmUpper(canvas: Canvas, side: Char, upperAng: Float, deg: Float) {
        val shX = if (side == 'r') rShX else lShX
        val shY = if (side == 'r') rShY else lShY
        val elX = if (side == 'r') rElX else lElX
        val elY = if (side == 'r') rElY else lElY
        val bmp = if (side == 'r') rUpperBmp else lUpperBmp

        canvas.save()
        canvas.translate(shX, shY)
        canvas.rotate(upperAng * deg)
        canvas.drawCircle(0f, 0f, 15f, skinPaint)
        bmp?.let { canvas.drawBitmap(it, -shX, -shY, bmpPaint) }
        if (showBones) {
            boneLinePaint.color = Color.parseColor("#00FFCC")
            canvas.drawLine(0f, 0f, elX - shX, elY - shY, boneLinePaint)
            boneDotPaint.color = Color.parseColor("#FF4488")
            canvas.drawCircle(0f, 0f, 6f, boneDotPaint)
        }
        canvas.restore()
    }

    private fun drawArmForeAndHand(
        canvas: Canvas,
        side: Char,
        upperAng: Float,
        foreAng: Float,
        handAng: Float,
        deg: Float,
    ) {
        val shX = if (side == 'r') rShX else lShX
        val shY = if (side == 'r') rShY else lShY
        val elX = if (side == 'r') rElX else lElX
        val elY = if (side == 'r') rElY else lElY
        val wrX = if (side == 'r') rWrX else lWrX
        val wrY = if (side == 'r') rWrY else lWrY
        val foreBmp = if (side == 'r') rForeBmp else lForeBmp
        val handBmp = if (side == 'r') rHandBmp else lHandBmp

        canvas.save()
        canvas.translate(shX, shY)
        canvas.rotate(upperAng * deg)
        canvas.translate(elX - shX, elY - shY)
        canvas.drawCircle(0f, 0f, 13.5f, skinPaint)
        canvas.rotate(foreAng * deg)
        foreBmp?.let { canvas.drawBitmap(it, -elX, -elY, bmpPaint) }

        canvas.translate(wrX - elX, wrY - elY)
        canvas.drawCircle(0f, 0f, 10.5f, skinPaint)
        canvas.rotate(handAng * deg)
        handBmp?.let { canvas.drawBitmap(it, -wrX, -wrY, bmpPaint) }

        // Exact forward-kinematics palm position in View pixels (safe under HW acceleration!)
        val uCos = cos(upperAng.toDouble()).toFloat()
        val uSin = sin(upperAng.toDouble()).toFloat()
        val fAng = upperAng + foreAng
        val fCos = cos(fAng.toDouble()).toFloat()
        val fSin = sin(fAng.toDouble()).toFloat()
        val hAng = fAng + handAng
        val hCos = cos(hAng.toDouble()).toFloat()
        val hSin = sin(hAng.toDouble()).toFloat()
        val elDx = elX - shX
        val elDy = elY - shY
        val wrDx = wrX - elX
        val wrDy = wrY - elY
        val palmRigX = shX + (elDx * uCos - elDy * uSin) + (wrDx * fCos - wrDy * fSin) - 38f * hSin
        val palmRigY = shY + (elDx * uSin + elDy * uCos) + (wrDx * fSin + wrDy * fCos) + 38f * hCos
        // Apply hip contrapposto transform + viewport scale/offset
        val bCos = cos(bodyRot.v.toDouble()).toFloat()
        val bSin = sin(bodyRot.v.toDouble()).toFloat()
        val px = (palmRigX - hipX) * scaleX.v
        val py = (palmRigY - hipY) * scaleY.v
        val worldX = hipX + bodyX.v + (px * bCos - py * bSin)
        val worldY = hipY + bodyY.v + (px * bSin + py * bCos)
        val viewX = curTx + worldX * curScale
        val viewY = curTy + worldY * curScale
        if (side == 'r') {
            rHandViewX = viewX
            rHandViewY = viewY
        } else {
            lHandViewX = viewX
            lHandViewY = viewY
        }

        if (showBones) {
            boneDotPaint.color = Color.parseColor("#FFE066")
            canvas.drawCircle(0f, 0f, 6f, boneDotPaint)
            boneDotPaint.color = Color.argb(90, 0, 255, 204)
            canvas.drawCircle(0f, 38f, 24f, boneDotPaint)
        }
        canvas.restore()
    }

    private fun burst(isHeart: Boolean, count: Int, xNorm: Float, yNorm: Float) {
        val colors = if (isHeart) {
            intArrayOf(
                Color.parseColor("#FF5D9E"),
                Color.parseColor("#FF94C2"),
                Color.parseColor("#FF3B7C"),
            )
        } else {
            intArrayOf(
                Color.parseColor("#FFE066"),
                Color.WHITE,
                Color.parseColor("#FBCFE8"),
                Color.parseColor("#C4B5FD"),
            )
        }
        repeat(count) {
            particles.add(
                Particle(
                    x = rigW * xNorm + (Random.nextFloat() - 0.5f) * 95f,
                    y = rigH * yNorm + (Random.nextFloat() - 0.5f) * 32f,
                    vx = (Random.nextFloat() - 0.5f) * 44f,
                    vy = -(48f + Random.nextFloat() * 64f),
                    size = (if (isHeart) 10f else 7f) + Random.nextFloat() * 8f,
                    life = 0f,
                    maxLife = 0.95f + Random.nextFloat() * 0.55f,
                    phase = Random.nextFloat() * 6.28f,
                    isHeart = isHeart,
                    color = colors[Random.nextInt(colors.size)],
                ),
            )
        }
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
                p.vy *= 0.98f
            }
        }
    }

    private fun drawParticles(canvas: Canvas) {
        for (p in particles) {
            val prog = (p.life / p.maxLife).coerceIn(0f, 1f)
            val alpha = (sin((min(1f, prog * 4f) * PI / 2.0)).toFloat() * (1f - prog)).coerceIn(0f, 1f)
            val wob = sin((p.life * 6f + p.phase).toDouble()).toFloat() * 7f
            val cx = p.x + wob
            val cy = p.y
            val r = p.size
            particlePaint.color = p.color
            particlePaint.alpha = (alpha * 255).toInt()
            particlePath.reset()
            if (p.isHeart) {
                particlePath.moveTo(cx, cy + r * 0.65f)
                particlePath.cubicTo(
                    cx - r * 1.15f, cy - r * 0.05f,
                    cx - r * 0.9f, cy - r * 1.05f,
                    cx, cy - r * 0.35f,
                )
                particlePath.cubicTo(
                    cx + r * 0.9f, cy - r * 1.05f,
                    cx + r * 1.15f, cy - r * 0.05f,
                    cx, cy + r * 0.65f,
                )
            } else {
                for (k in 0 until 8) {
                    val ang = k * PI / 4.0
                    val rad = if (k % 2 == 0) r else r * 0.28f
                    val px = cx + (cos(ang) * rad).toFloat()
                    val py = cy + (sin(ang) * rad).toFloat()
                    if (k == 0) particlePath.moveTo(px, py) else particlePath.lineTo(px, py)
                }
            }
            particlePath.close()
            canvas.drawPath(particlePath, particlePaint)
        }
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    private fun smooth01(x: Float): Float {
        val c = x.coerceIn(0f, 1f)
        return c * c * (3f - 2f * c)
    }
}
