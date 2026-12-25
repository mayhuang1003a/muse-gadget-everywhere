package ai.muse.gadgeteverywhere

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.view.View
import kotlin.math.sin

/**
 * Echo fork avatar in the echo-muse style: a small cream ghost inside a
 * pale circle. Idle breathes and blinks, listening pulses rings around
 * the circle, thinking shows dots, speaking opens and closes the mouth.
 * Canvas only, no assets.
 */
class MuseAvatarView(context: Context) : View(context) {
    enum class State { IDLE, LISTENING, THINKING, SPEAKING }

    var state: State = State.IDLE
        set(value) { field = value; invalidate() }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF4A3B32.toInt() }
    private val cheek = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x66F2A49B }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; color = 0xFF7FD4FF.toInt()
    }
    private val blob = Path()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val now = SystemClock.uptimeMillis()
        val cx = width / 2f
        val cy = height / 2f
        val circleR = minOf(width, height) * 0.46f

        if (state == State.LISTENING) {
            for (i in 0..2) {
                val phase = ((now / 1400f) + i / 3f) % 1f
                ring.strokeWidth = circleR * 0.03f
                ring.alpha = ((1f - phase) * 170).toInt()
                canvas.drawCircle(cx, cy, circleR * (1f + phase * 0.14f), ring)
            }
        }

        // Pale circle backdrop.
        paint.shader = RadialGradient(cx, cy - circleR * 0.3f, circleR * 1.3f,
            intArrayOf(0xFFF4EEF8.toInt(), 0xFFDCD2EA.toInt()), null, Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy, circleR, paint)
        paint.shader = null

        // Cream ghost body, breathing.
        val breathe = 1f + 0.015f * sin(now / 900.0).toFloat()
        val r = circleR * 0.62f * breathe
        val bob = (sin(now / 900.0) * circleR * 0.02).toFloat()
        val top = cy + bob - r * 1.05f
        val bottom = cy + bob + r * 1.15f
        paint.shader = RadialGradient(cx - r * 0.3f, top, r * 2.2f,
            intArrayOf(0xFFFFF6E8.toInt(), 0xFFF3DFC4.toInt()), null, Shader.TileMode.CLAMP)
        blob.reset()
        blob.moveTo(cx - r, bottom)
        blob.cubicTo(cx - r, top + r * 0.25f, cx - r * 0.5f, top, cx, top)
        blob.cubicTo(cx + r * 0.5f, top, cx + r, top + r * 0.25f, cx + r, bottom)
        val wave = r * 0.14f
        for (i in 0 until 4) {
            val x1 = cx + r - (i * 2 + 1) * r / 4f
            val x2 = cx + r - (i * 2 + 2) * r / 4f
            blob.quadTo(x1, bottom + wave, x2, bottom)
        }
        blob.close()
        canvas.drawPath(blob, paint)
        paint.shader = null

        // Inner face.
        val faceCy = cy + bob - r * 0.28f
        paint.color = 0xFFFFFBF4.toInt()
        canvas.drawOval(RectF(cx - r * 0.58f, faceCy - r * 0.52f, cx + r * 0.58f, faceCy + r * 0.52f), paint)

        // Cheeks.
        canvas.drawCircle(cx - r * 0.4f, faceCy + r * 0.18f, r * 0.11f, cheek)
        canvas.drawCircle(cx + r * 0.4f, faceCy + r * 0.18f, r * 0.11f, cheek)

        // Tiny dot eyes, blinking.
        val blinkPhase = (now % 3600) / 3600f
        val eyeScale = if (blinkPhase > 0.96f) 0.15f else 1f
        for (side in intArrayOf(-1, 1)) {
            val ex = cx + side * r * 0.24f
            canvas.drawOval(RectF(ex - r * 0.045f, faceCy - r * 0.06f * eyeScale,
                ex + r * 0.045f, faceCy + r * 0.06f * eyeScale), ink)
        }

        // Mouth by state.
        val mouthY = faceCy + r * 0.24f
        ink.style = Paint.Style.STROKE
        ink.strokeCap = Paint.Cap.ROUND
        ink.strokeWidth = r * 0.045f
        when (state) {
            State.IDLE -> canvas.drawArc(
                RectF(cx - r * 0.11f, mouthY - r * 0.1f, cx + r * 0.11f, mouthY + r * 0.1f),
                25f, 130f, false, ink)
            State.LISTENING -> {
                ink.style = Paint.Style.FILL
                canvas.drawOval(RectF(cx - r * 0.06f, mouthY - r * 0.08f, cx + r * 0.06f, mouthY + r * 0.08f), ink)
            }
            State.THINKING -> {
                canvas.drawLine(cx - r * 0.08f, mouthY, cx + r * 0.08f, mouthY, ink)
                ink.style = Paint.Style.FILL
                for (i in 0..2) {
                    val lift = sin(now / 300.0 + i * 1.1).toFloat() * r * 0.04f
                    canvas.drawCircle(cx + (i - 1) * r * 0.26f, top - r * 0.22f + lift, r * 0.05f, ink)
                }
            }
            State.SPEAKING -> {
                ink.style = Paint.Style.FILL
                val open = 0.05f + 0.07f * (0.5f + 0.5f * sin(now / 110.0).toFloat())
                canvas.drawOval(RectF(cx - r * 0.1f, mouthY - r * open, cx + r * 0.1f, mouthY + r * open), ink)
            }
        }
        ink.style = Paint.Style.FILL

        postInvalidateDelayed(33)
    }
}
