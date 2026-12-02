package com.karamatsu.shinju

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * One continuous ~19.5 s performance drawn with Canvas.
 *
 *  0.0 - 3.0   Opening    darkness, shadows, falling leaves, 花天狂骨
 *  3.0 - 7.0   Act I      two mirrored ink wounds
 *  7.0 - 10.5  Act II     dark stains spreading
 * 10.5 - 14.0  Act III    black water rising with ripples
 * 14.0 - 16.5  Final act  white thread, cut at 15.8 s
 * 16.5 - 19.5  Reveal     title held, fade to black
 *
 * All objects are allocated up front or in onSizeChanged; onDraw allocates nothing.
 */
class BankaiView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var onFinished: (() -> Unit)? = null
    val isPlaying: Boolean get() = animator?.isRunning == true

    private var animator: ValueAnimator? = null
    private var t = 0f // current time in seconds

    private val density = resources.displayMetrics.density
    private val rnd = Random(7)

    // ---- paints ----
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val shaderPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val vignettePaint = Paint()
    private val waterPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SERIF, Typeface.NORMAL)
    }
    private val latinPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
    }

    // A soft round blot (radius 100 at the origin), positioned per use via a matrix.
    private val blot = RadialGradient(
        0f, 0f, 100f,
        intArrayOf(Color.argb(255, 4, 4, 6), Color.argb(200, 8, 8, 10), Color.TRANSPARENT),
        floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP
    )
    private val glow = RadialGradient(
        0f, 0f, 100f,
        intArrayOf(Color.argb(90, 201, 168, 92), Color.TRANSPARENT),
        null, Shader.TileMode.CLAMP
    )
    private val shaderMatrix = Matrix()
    private val path = Path()

    // ---- leaves ----
    private val leafCount = 42
    private val leafX = FloatArray(leafCount)
    private val leafSpeed = FloatArray(leafCount)
    private val leafPhase = FloatArray(leafCount)
    private val leafSize = FloatArray(leafCount)
    private val leafSpin = FloatArray(leafCount)
    private val leafColor = IntArray(leafCount)
    private val leafPath = Path().apply {
        moveTo(-1f, 0f)
        quadTo(0f, -0.45f, 1f, 0f)
        quadTo(0f, 0.45f, -1f, 0f)
        close()
    }

    // ---- ink wound (Act I) ----
    private val inkCount = 70
    private val inkX = FloatArray(inkCount)
    private val inkY = FloatArray(inkCount)
    private val inkR = FloatArray(inkCount)

    // ---- stains (Act II) ----
    private val stainCount = 26
    private val stainX = FloatArray(stainCount)
    private val stainY = FloatArray(stainCount)
    private val stainR = FloatArray(stainCount)
    private val stainDelay = FloatArray(stainCount)

    // ---- ripples (Act III) ----
    private val rippleCount = 9
    private val rippleX = FloatArray(rippleCount)
    private val rippleY = FloatArray(rippleCount)
    private val rippleStart = FloatArray(rippleCount)

    init {
        setBackgroundColor(Color.BLACK)
        val leafColors = intArrayOf(
            Color.rgb(201, 168, 92), Color.rgb(150, 124, 70), Color.rgb(120, 116, 108),
            Color.rgb(90, 86, 80), Color.rgb(176, 150, 96)
        )
        for (i in 0 until leafCount) {
            leafX[i] = rnd.nextFloat()
            leafSpeed[i] = 0.05f + rnd.nextFloat() * 0.07f
            leafPhase[i] = rnd.nextFloat()
            leafSize[i] = (5f + rnd.nextFloat() * 9f) * density
            leafSpin[i] = (rnd.nextFloat() - 0.5f) * 240f
            leafColor[i] = leafColors[i % leafColors.size]
        }
        for (i in 0 until rippleCount) {
            rippleStart[i] = 10.8f + i * 0.42f + rnd.nextFloat() * 0.3f
        }
        for (i in 0 until stainCount) stainDelay[i] = rnd.nextFloat() * 2.4f
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w == 0 || h == 0) return
        val r = Random(11)

        // Ink wound: a brush stroke on the left half, curving diagonally. Mirrored when drawn.
        for (i in 0 until inkCount) {
            val p = i / (inkCount - 1f)
            inkX[i] = w * (0.12f + 0.30f * p) + (r.nextFloat() - 0.5f) * 6f * density
            inkY[i] = h * (0.30f + 0.36f * p) + sin(p * PI.toFloat() * 1.3f) * 30f * density
            // Thick in the middle, tapering at both ends, with a little brush texture.
            inkR[i] = (3f + 13f * sin(p * PI.toFloat())) * density * (0.75f + r.nextFloat() * 0.5f)
        }
        for (i in 0 until stainCount) {
            stainX[i] = r.nextFloat() * w
            stainY[i] = r.nextFloat() * h
            stainR[i] = (0.10f + r.nextFloat() * 0.22f) * min(w, h)
        }
        for (i in 0 until rippleCount) {
            rippleX[i] = (0.15f + r.nextFloat() * 0.7f) * w
            rippleY[i] = (0.25f + r.nextFloat() * 0.6f) * h
        }

        vignettePaint.shader = RadialGradient(
            w / 2f, h / 2f, max(w, h) * 0.75f,
            intArrayOf(Color.TRANSPARENT, Color.argb(120, 0, 0, 0), Color.BLACK),
            floatArrayOf(0.35f, 0.75f, 1f), Shader.TileMode.CLAMP
        )
        waterPaint.shader = LinearGradient(
            0f, 0f, 0f, h.toFloat(),
            Color.rgb(16, 18, 22), Color.rgb(2, 2, 4), Shader.TileMode.CLAMP
        )
        textPaint.textSize = min(w, h) * 0.11f
        latinPaint.textSize = min(w, h) * 0.055f
    }

    fun play() {
        stop()
        t = 0f
        animator = ValueAnimator.ofFloat(0f, DURATION).apply {
            duration = (DURATION * 1000).toLong()
            interpolator = LinearInterpolator()
            addUpdateListener {
                t = it.animatedValue as Float
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                private var cancelled = false
                override fun onAnimationCancel(animation: Animator) { cancelled = true }
                override fun onAnimationEnd(animation: Animator) {
                    if (!cancelled) onFinished?.invoke()
                }
            })
            start()
        }
    }

    fun stop() {
        animator?.let {
            it.removeAllUpdateListeners()
            it.cancel()
        }
        animator = null
    }

    override fun onDetachedFromWindow() {
        stop()
        super.onDetachedFromWindow()
    }

    // ------------------------------------------------------------------ drawing

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w == 0f) return
        canvas.drawColor(Color.BLACK)

        drawAtmosphere(canvas, w, h)
        drawInkWounds(canvas, w, h)
        drawStains(canvas, w, h)
        drawWater(canvas, w, h)
        drawLeaves(canvas, w, h)
        drawThreadAndCut(canvas, w, h)
        drawTexts(canvas, w, h)

        canvas.drawRect(0f, 0f, w, h, vignettePaint)

        // Final fade to black, and the white flash of the cut.
        val fadeOut = ramp(t, 18.3f, 19.4f)
        if (fadeOut > 0f) {
            fill.color = Color.argb((fadeOut * 255).toInt(), 0, 0, 0)
            canvas.drawRect(0f, 0f, w, h, fill)
        }
        val flash = if (t >= CUT) 1f - ramp(t, CUT, CUT + 0.7f) else 0f
        if (flash > 0f) {
            fill.color = Color.argb((flash * flash * 230).toInt(), 240, 236, 225)
            canvas.drawRect(0f, 0f, w, h, fill)
        }
    }

    /** Charcoal haze and drifting shadows; gold glow pulses gently. */
    private fun drawAtmosphere(canvas: Canvas, w: Float, h: Float) {
        val a = ramp(t, 0.3f, 3.0f) * (1f - ramp(t, 12.5f, 14.0f) * 0.7f)
        if (a <= 0f) return
        fill.color = Color.argb((a * 255).toInt(), 18, 18, 20)
        canvas.drawRect(0f, 0f, w, h, fill)

        // Drifting ink shadows.
        shaderPaint.shader = blot
        for (i in 0 until 4) {
            val cx = w * (0.2f + 0.6f * ((i * 0.37f + t * 0.015f) % 1f))
            val cy = h * (0.25f + 0.17f * i) + sin(t * 0.4f + i) * 20f * density
            setBlot(cx, cy, max(w, h) * 0.45f)
            shaderPaint.alpha = (a * 150).toInt()
            canvas.drawCircle(cx, cy, max(w, h) * 0.45f, shaderPaint)
        }
        // Subtle gold glow in the centre.
        shaderPaint.shader = glow
        val pulse = 0.6f + 0.4f * sin(t * 1.3f)
        setBlot(w / 2f, h * 0.42f, min(w, h) * 0.6f)
        shaderPaint.alpha = (a * pulse * 255).toInt()
        canvas.drawCircle(w / 2f, h * 0.42f, min(w, h) * 0.6f, shaderPaint)
    }

    /** Act I: two mirrored ink strokes, painted gradually — shared wounds. */
    private fun drawInkWounds(canvas: Canvas, w: Float, h: Float) {
        val grow = ramp(t, 3.4f, 6.0f)
        val visible = 1f - ramp(t, 10.0f, 12.0f)
        if (grow <= 0f || visible <= 0f) return
        val n = (inkCount * easeOut(grow)).toInt()
        for (side in 0..1) {
            canvas.save()
            if (side == 1) canvas.scale(-1f, 1f, w / 2f, h / 2f)
            // Soft bleed beneath the stroke.
            fill.color = Color.argb((60 * visible).toInt(), 70, 66, 60)
            for (i in 0 until n) canvas.drawCircle(inkX[i], inkY[i], inkR[i] * 2.0f, fill)
            // Core stroke.
            fill.color = Color.argb((235 * visible).toInt(), 6, 6, 8)
            for (i in 0 until n) canvas.drawCircle(inkX[i], inkY[i], inkR[i], fill)
            // Thin pale edge, like light catching wet ink.
            stroke.strokeWidth = 1f * density
            stroke.color = Color.argb((90 * visible).toInt(), 200, 190, 170)
            for (i in 0 until n step 3) canvas.drawCircle(inkX[i], inkY[i], inkR[i], stroke)
            canvas.restore()
        }
    }

    /** Act II: dark stains bloom one by one until shadows swallow the scene. */
    private fun drawStains(canvas: Canvas, w: Float, h: Float) {
        val start = 7.2f
        if (t < start) return
        val fade = 1f - ramp(t, 13.0f, 14.5f)
        if (fade <= 0f) return
        shaderPaint.shader = blot
        for (i in 0 until stainCount) {
            val p = ramp(t, start + stainDelay[i], start + stainDelay[i] + 2.2f)
            if (p <= 0f) continue
            val r = stainR[i] * easeOut(p)
            setBlot(stainX[i], stainY[i], r)
            shaderPaint.alpha = (fade * 230).toInt()
            canvas.drawCircle(stainX[i], stainY[i], r, shaderPaint)
        }
        // A few faint gold rims, so the stains read as spreading pools.
        stroke.strokeWidth = 1.2f * density
        for (i in 0 until stainCount step 3) {
            val p = ramp(t, start + stainDelay[i], start + stainDelay[i] + 2.2f)
            if (p <= 0f) continue
            stroke.color = Color.argb((fade * (1f - p) * 120).toInt(), 201, 168, 92)
            canvas.drawCircle(stainX[i], stainY[i], stainR[i] * easeOut(p) * 0.6f, stroke)
        }
    }

    /** Act III: black water rises with a moving surface and spreading ripples. */
    private fun drawWater(canvas: Canvas, w: Float, h: Float) {
        val rise = ramp(t, 10.5f, 13.8f)
        if (rise <= 0f) return
        val level = h * (1f - 1.08f * easeInOut(rise)) // y of the water surface
        val after = 1f - ramp(t, 16.5f, 17.5f) * 0.6f

        path.rewind()
        path.moveTo(0f, h)
        var x = 0f
        val stepX = w / 40f
        val amp = 10f * density * (1f - rise * 0.5f)
        while (x <= w + stepX) {
            val y = level + sin(x / w * 9f + t * 2.2f) * amp + sin(x / w * 23f - t * 3.1f) * amp * 0.35f
            path.lineTo(x, y)
            x += stepX
        }
        path.lineTo(w, h)
        path.close()
        waterPaint.alpha = (255 * after).toInt()
        canvas.drawPath(path, waterPaint)

        // Pale gleam on the surface.
        if (level > 0f) {
            stroke.strokeWidth = 1.5f * density
            stroke.color = Color.argb((110 * (1f - rise)).toInt() + 30, 170, 170, 175)
            path.rewind()
            x = 0f
            while (x <= w + stepX) {
                val y = level + sin(x / w * 9f + t * 2.2f) * amp + sin(x / w * 23f - t * 3.1f) * amp * 0.35f
                if (x == 0f) path.moveTo(x, y) else path.lineTo(x, y)
                x += stepX
            }
            canvas.drawPath(path, stroke)
        }

        // Ripples: expanding flattened rings.
        stroke.strokeWidth = 1.4f * density
        for (i in 0 until rippleCount) {
            val age = t - rippleStart[i]
            if (age < 0f || age > 2.6f) continue
            val p = age / 2.6f
            val rx = (20f + p * 0.45f * w)
            val ry = rx * 0.28f
            val cy = max(rippleY[i], level + 20f * density)
            stroke.color = Color.argb(((1f - p) * 150 * after).toInt(), 150, 150, 158)
            canvas.drawOval(rippleX[i] - rx, cy - ry, rippleX[i] + rx, cy + ry, stroke)
            stroke.color = Color.argb(((1f - p) * 70 * after).toInt(), 201, 168, 92)
            canvas.drawOval(rippleX[i] - rx * 0.6f, cy - ry * 0.6f, rippleX[i] + rx * 0.6f, cy + ry * 0.6f, stroke)
        }
    }

    /** Falling leaves through the whole performance, scattered by the cut. */
    private fun drawLeaves(canvas: Canvas, w: Float, h: Float) {
        val a = ramp(t, 0.8f, 3.5f) * (1f - ramp(t, 18.0f, 19.0f))
        if (a <= 0f) return
        val burst = if (t > CUT) ramp(t, CUT, CUT + 2.5f) else 0f
        for (i in 0 until leafCount) {
            val fall = (leafPhase[i] + t * leafSpeed[i]) % 1.2f - 0.1f
            var x = leafX[i] * w + sin(t * 0.9f + i) * 30f * density
            var y = fall * h
            // The cut throws leaves outward from the centre.
            if (burst > 0f) {
                x += (x - w / 2f) * burst * 0.6f
                y += (y - h / 2f) * burst * 0.4f
            }
            val s = leafSize[i]
            canvas.save()
            canvas.translate(x, y)
            canvas.rotate(t * leafSpin[i] + i * 37f)
            canvas.scale(s, s * (0.6f + 0.4f * abs(sin(t * 2f + i))))
            fill.color = leafColor[i]
            fill.alpha = (a * 200).toInt()
            canvas.drawPath(leafPath, fill)
            canvas.restore()
        }
    }

    /** Final act: a white thread crosses the darkness; at CUT it is severed. */
    private fun drawThreadAndCut(canvas: Canvas, w: Float, h: Float) {
        if (t < 14.0f || t > 17.6f) return
        val y0 = h * 0.5f
        if (t < CUT) {
            val p = easeInOut(ramp(t, 14.0f, 15.3f))
            val tension = ramp(t, 15.0f, CUT)
            val endX = w * p
            path.rewind()
            var x = 0f
            val step = w / 60f
            while (x <= endX) {
                val wave = sin(x / w * 12f + t * 5f) * 6f * density * (1f - tension)
                if (x == 0f) path.moveTo(x, y0 + wave) else path.lineTo(x, y0 + wave)
                x += step
            }
            // Glow then core.
            stroke.strokeWidth = 7f * density
            stroke.color = Color.argb(40, 255, 255, 255)
            canvas.drawPath(path, stroke)
            stroke.strokeWidth = (1.2f + tension) * density
            stroke.color = Color.argb(240, 245, 243, 236)
            canvas.drawPath(path, stroke)
        } else {
            // Severed halves recoil and fade.
            val p = ramp(t, CUT, 17.6f)
            val e = easeOut(p)
            val alpha = ((1f - p) * 230).toInt()
            stroke.strokeWidth = 1.5f * density
            stroke.color = Color.argb(alpha, 245, 243, 236)
            val gap = w * 0.5f * e
            canvas.drawLine(0f, y0 + e * 40f * density, w / 2f - gap, y0 + e * 90f * density, stroke)
            canvas.drawLine(w / 2f + gap, y0 - e * 90f * density, w, y0 - e * 40f * density, stroke)
            // Single diagonal slash of light — the cutting stroke.
            val slash = 1f - ramp(t, CUT, CUT + 0.9f)
            if (slash > 0f) {
                stroke.strokeWidth = (2f + 10f * slash) * density
                stroke.color = Color.argb((slash * 255).toInt(), 255, 252, 245)
                canvas.drawLine(w * 0.15f, h * 0.85f, w * 0.85f, h * 0.15f, stroke)
                // Faint crimson echo, abstract only.
                stroke.strokeWidth = 2f * density
                stroke.color = Color.argb((slash * 120).toInt(), 140, 20, 24)
                canvas.drawLine(w * 0.16f, h * 0.86f + 6f * density, w * 0.86f, h * 0.16f + 6f * density, stroke)
            }
        }
    }

    private fun drawTexts(canvas: Canvas, w: Float, h: Float) {
        val cx = w / 2f
        val big = textPaint.textSize
        val small = latinPaint.textSize

        // Opening: 花天狂骨
        drawCaption(canvas, "花天狂骨", null, cx, h * 0.45f, 1.0f, 3.2f, big * 1.2f, small)

        // Act titles near the bottom third.
        val ay = h * 0.80f
        drawCaption(canvas, "一段目 躊躇疵分合", "ICHIDANME · TAMERAIKIZU NO WAKACHIAI", cx, ay, 3.3f, 6.9f, big * 0.55f, small * 0.62f)
        drawCaption(canvas, "二段目 慚愧の褥", "NIDANME · ZANKI NO SHITONE", cx, ay, 7.1f, 10.4f, big * 0.55f, small * 0.62f)
        drawCaption(canvas, "三段目 断魚淵", "SANDANME · DANGYO NO FUCHI", cx, h * 0.20f, 10.6f, 13.9f, big * 0.55f, small * 0.62f)
        drawCaption(canvas, "〆の段 糸切鋏血染喉", "SHIME NO DAN · ITOKIRIBASAMI CHIZOME NO NODOBUE", cx, h * 0.22f, 14.1f, 15.75f, big * 0.5f, small * 0.55f)

        // Final reveal.
        val a = ramp(t, 16.4f, 17.4f)
        if (a > 0f) {
            val alpha = (a * 255).toInt()
            textPaint.textSize = big * 0.95f
            textPaint.color = Color.argb(alpha, 232, 226, 208)
            canvas.drawText("花天狂骨枯松心中", cx, h * 0.46f, textPaint)
            latinPaint.textSize = small
            latinPaint.letterSpacing = 0.3f + (1f - a) * 0.2f
            latinPaint.color = Color.argb(alpha, 201, 168, 92)
            canvas.drawText("KATEN KYOKOTSU", cx, h * 0.46f + small * 2.6f, latinPaint)
            latinPaint.color = Color.argb((a * 220).toInt(), 200, 196, 186)
            canvas.drawText("KARAMATSU SHINJU", cx, h * 0.46f + small * 4.2f, latinPaint)
            // Thin gold rule between title lines.
            stroke.strokeWidth = 1f * density
            stroke.color = Color.argb((a * 160).toInt(), 201, 168, 92)
            val half = w * 0.25f * easeOut(a)
            canvas.drawLine(cx - half, h * 0.46f + small * 1.1f, cx + half, h * 0.46f + small * 1.1f, stroke)
        }
        textPaint.textSize = big
        latinPaint.textSize = small
        latinPaint.letterSpacing = 0f
    }

    /** Fades a caption in and out between [from] and [to], with a slow upward drift. */
    private fun drawCaption(
        canvas: Canvas, jp: String, romaji: String?, cx: Float, y: Float,
        from: Float, to: Float, jpSize: Float, romajiSize: Float
    ) {
        if (t < from || t > to) return
        val a = min(ramp(t, from, from + 0.9f), 1f - ramp(t, to - 0.7f, to))
        if (a <= 0f) return
        val drift = (1f - ramp(t, from, to)) * 12f * density
        textPaint.textSize = jpSize
        textPaint.color = Color.argb((a * 240).toInt(), 232, 226, 208)
        canvas.drawText(jp, cx, y + drift, textPaint)
        if (romaji != null) {
            latinPaint.textSize = romajiSize
            latinPaint.letterSpacing = 0.18f
            latinPaint.color = Color.argb((a * 200).toInt(), 201, 168, 92)
            // Shrink overly long romaji to fit the screen width.
            val maxW = width * 0.9f
            val tw = latinPaint.measureText(romaji)
            if (tw > maxW) latinPaint.textSize = romajiSize * maxW / tw
            canvas.drawText(romaji, cx, y + drift + jpSize * 0.75f, latinPaint)
        }
    }

    private fun setBlot(cx: Float, cy: Float, r: Float) {
        shaderMatrix.setScale(r / 100f, r / 100f)
        shaderMatrix.postTranslate(cx, cy)
        shaderPaint.shader.setLocalMatrix(shaderMatrix)
    }

    private fun ramp(v: Float, a: Float, b: Float): Float =
        if (v <= a) 0f else if (v >= b) 1f else (v - a) / (b - a)

    private fun easeOut(p: Float): Float = 1f - (1f - p) * (1f - p)
    private fun easeInOut(p: Float): Float = p * p * (3f - 2f * p)

    companion object {
        const val DURATION = 19.5f
        const val CUT = 15.8f
    }
}
