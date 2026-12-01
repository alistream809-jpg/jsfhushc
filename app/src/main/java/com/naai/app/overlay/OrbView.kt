package com.naai.app.overlay

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.SweepGradient
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.min
import kotlin.math.sin

/** Futuristic animated orb used as the floating NaAi button (and as a preview in the iOS module). */
class OrbView(ctx: Context) : View(ctx) {
    var pack: String = "orb"
        set(v) { field = v; invalidate() }
    var speed: Float = 1f
        set(v) { field = v; restart() }

    private val green = 0xFF39FF9C.toInt()
    private val blue = 0xFF3AA0FF.toInt()
    private val ringP = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val fillP = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glowP = Paint(Paint.ANTI_ALIAS_FLAG)
    private val star = Path()
    private var phase = 0f
    private var sweep: Shader? = null
    private var glow: Shader? = null
    private var starGrad: Shader? = null
    private var iosGrad: Shader? = null
    private var animator: ValueAnimator? = null

    private fun restart() {
        animator?.cancel()
        animator = null
        if (speed > 0f && isAttachedToWindow) {
            animator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = (3600 / speed).toLong()
                repeatCount = ValueAnimator.INFINITE
                interpolator = LinearInterpolator()
                addUpdateListener { phase = it.animatedValue as Float; invalidate() }
                start()
            }
        } else {
            phase = 0f
            invalidate()
        }
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); restart() }
    override fun onDetachedFromWindow() { animator?.cancel(); animator = null; super.onDetachedFromWindow() }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        val cx = w / 2f
        val cy = h / 2f
        val r = min(w, h) / 2f
        sweep = SweepGradient(cx, cy, intArrayOf(green, blue, green), null)
        glow = RadialGradient(cx, cy, r, intArrayOf(0x9939FF9C.toInt(), 0x003AA0FF), null, Shader.TileMode.CLAMP)
        starGrad = LinearGradient(cx - r * 0.5f, cy - r * 0.5f, cx + r * 0.5f, cy + r * 0.5f, intArrayOf(0xFFFFFFFF.toInt(), green, blue), null, Shader.TileMode.CLAMP)
        iosGrad = LinearGradient(cx - r, cy - r, cx + r, cy + r, intArrayOf(0xFF5AC8FA.toInt(), 0xFF0A84FF.toInt()), null, Shader.TileMode.CLAMP)
    }

    private fun makeStar(cx: Float, cy: Float, s: Float) {
        val k = s * 0.22f
        star.reset()
        star.moveTo(cx, cy - s)
        star.quadTo(cx + k, cy - k, cx + s, cy)
        star.quadTo(cx + k, cy + k, cx, cy + s)
        star.quadTo(cx - k, cy + k, cx - s, cy)
        star.quadTo(cx - k, cy - k, cx, cy - s)
        star.close()
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = min(width, height) / 2f
        val pulse = 0.5f + 0.5f * sin(phase * 6.2831855f)
        val disk = r * 0.66f

        if (pack != "ios") {
            glowP.shader = glow
            glowP.alpha = (110 + 110 * pulse).toInt()
            canvas.drawCircle(cx, cy, r, glowP)
        }
        when (pack) {
            "ios" -> {
                fillP.shader = iosGrad
                fillP.alpha = 235
                canvas.drawCircle(cx, cy, disk, fillP)
                ringP.shader = null
                ringP.color = 0x66FFFFFF
                ringP.strokeWidth = r * 0.05f
                canvas.drawCircle(cx, cy, disk - r * 0.03f, ringP)
                fillP.shader = null
                fillP.color = 0xFFFFFFFF.toInt()
                makeStar(cx, cy, disk * 0.55f)
                canvas.drawPath(star, fillP)
            }
            "ring" -> {
                canvas.save()
                canvas.rotate(phase * 360f, cx, cy)
                ringP.shader = sweep
                ringP.strokeWidth = r * 0.12f
                canvas.drawCircle(cx, cy, disk, ringP)
                canvas.restore()
                fillP.shader = null
                fillP.color = green
                canvas.drawCircle(cx, cy, disk * (0.22f + 0.06f * pulse), fillP)
            }
            "spark" -> {
                fillP.shader = starGrad
                fillP.alpha = 255
                makeStar(cx, cy, disk * (1.0f + 0.08f * pulse))
                canvas.drawPath(star, fillP)
            }
            else -> {
                fillP.shader = null
                fillP.color = 0xE6070B10.toInt()
                canvas.drawCircle(cx, cy, disk, fillP)
                canvas.save()
                canvas.rotate(phase * 360f, cx, cy)
                ringP.shader = sweep
                ringP.strokeWidth = r * 0.1f
                canvas.drawCircle(cx, cy, disk, ringP)
                canvas.restore()
                fillP.shader = starGrad
                fillP.alpha = 255
                makeStar(cx, cy, disk * 0.5f)
                canvas.drawPath(star, fillP)
            }
        }
    }
}
