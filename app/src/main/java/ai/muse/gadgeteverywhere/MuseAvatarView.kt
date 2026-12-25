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
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Echo fork avatar: a soft rounded face wearing the Muse spark, animated
 * by state. Idle breathes and blinks, listening pulses rings, thinking
 * spins the spark faster with dots, speaking opens and closes the mouth.
 * Drawn with Canvas only, so it costs no assets and no dependencies.
 */
class MuseAvatarView(context: Context) : View(context) {
    enum class State { IDLE, LISTENING, THINKING, SPEAKING }

    var state: State = State.IDLE
        set(value) { field = value; invalidate() }

    private val face = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF1B2436.toInt() }
    private val cheek = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x55FF9E9E }
    private val spark = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF2E7CD6.toInt(); strokeCap = Paint.Cap.ROUND
    }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; color = 0xFF6EB4FF.toInt()
    }
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val blob = Path()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val now = SystemClock.uptimeMillis()
        val cx = width / 2f
        val cy = height / 2f
        val base = minOf(width, height) * 0.34f
        val breathe = 1f + 0.02f * sin(now / 900.0).toFloat()
        val r = base * breathe
        val bob = (sin(now / 900.0) * base * 0.03).toFloat()

        // Soft halo behind the face, stronger while listening.
        val haloAlpha = if (state == State.LISTENING) 90 else 55
        glow.shader = RadialGradient(cx, cy + bob, r * 1.9f,
            intArrayOf((haloAlpha shl 24) or 0x6EB4FF, 0x006EB4FF), null, Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy + bob, r * 1.9f, glow)

        if (state == State.LISTENING) {
            for (i in 0..2) {
                val phase = ((now / 1400f) + i / 3f) % 1f
                ring.strokeWidth = r * 0.05f
                ring.alpha = ((1f - phase) * 160).toInt()
                canvas.drawCircle(cx, cy + bob, r * (1.15f + phase * 0.75f), ring)
            }
        }

        // Rounded ghost-like face.
        face.shader = RadialGradient(cx - r * 0.3f, cy + bob - r * 0.4f, r * 1.6f,
            intArrayOf(0xFFFFFBF2.toInt(), 0xFFFFE3C2.toInt()), null, Shader.TileMode.CLAMP)
        blob.reset()
        val top = cy + bob - r
        val bottom = cy + bob + r * 0.92f
        blob.moveTo(cx - r, bottom)
        blob.cubicTo(cx - r, top + r * 0.2f, cx - r * 0.55f, top, cx, top)
        blob.cubicTo(cx + r * 0.55f, top, cx + r, top + r * 0.2f, cx + r, bottom)
        val wave = r * 0.16f
        for (i in 0 until 4) {
            val x1 = cx + r - (i * 2 + 1) * r / 4f
            val x2 = cx + r - (i * 2 + 2) * r / 4f
            blob.quadTo(x1, bottom + wave, x2, bottom)
        }
        blob.close()
        canvas.drawPath(blob, face)

        // Cheeks.
        canvas.drawCircle(cx - r * 0.52f, cy + bob + r * 0.28f, r * 0.16f, cheek)
        canvas.drawCircle(cx + r * 0.52f, cy + bob + r * 0.28f, r * 0.16f, cheek)

        // Eyes, blinking every few seconds.
        val blinkPhase = (now % 3600) / 3600f
        val eyeScale = if (blinkPhase > 0.96f) 0.12f else 1f
        val eyeY = cy + bob - r * 0.05f
        for (side in intArrayOf(-1, 1)) {
            val ex = cx + side * r * 0.34f
            canvas.drawOval(RectF(ex - r * 0.09f, eyeY - r * 0.13f * eyeScale,
                ex + r * 0.09f, eyeY + r * 0.13f * eyeScale), ink)
            if (eyeScale > 0.5f) {
                val shine = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }
                canvas.drawCircle(ex + r * 0.03f, eyeY - r * 0.05f, r * 0.03f, shine)
            }
        }

        // Mouth by state.
        val mouthY = cy + bob + r * 0.34f
        ink.style = Paint.Style.STROKE
        ink.strokeCap = Paint.Cap.ROUND
        when (state) {
            State.IDLE -> {
                ink.strokeWidth = r * 0.07f
                canvas.drawArc(RectF(cx - r * 0.2f, mouthY - r * 0.16f, cx + r * 0.2f, mouthY + r * 0.16f),
                    20f, 140f, false, ink)
            }
            State.LISTENING -> {
                ink.style = Paint.Style.FILL
                canvas.drawOval(RectF(cx - r * 0.1f, mouthY - r * 0.12f, cx + r * 0.1f, mouthY + r * 0.12f), ink)
            }
            State.THINKING -> {
                ink.strokeWidth = r * 0.07f
                canvas.drawLine(cx - r * 0.14f, mouthY, cx + r * 0.14f, mouthY, ink)
                ink.style = Paint.Style.FILL
                for (i in 0..2) {
                    val lift = sin(now / 300.0 + i * 1.1).toFloat() * r * 0.05f
                    canvas.drawCircle(cx + (i - 1) * r * 0.34f, top - r * 0.34f + lift, r * 0.07f, ink)
                }
            }
            State.SPEAKING -> {
                ink.style = Paint.Style.FILL
                val open = 0.1f + 0.1f * (0.5f + 0.5f * sin(now / 110.0).toFloat())
                canvas.drawOval(RectF(cx - r * 0.16f, mouthY - r * open, cx + r * 0.16f, mouthY + r * open), ink)
            }
        }
        ink.style = Paint.Style.FILL

        // The Muse spark on the forehead, slowly turning; faster while thinking.
        val speed = if (state == State.THINKING) 500.0 else 2600.0
        val angle = (now / speed * PI).toFloat()
        val sx = cx
        val sy = cy + bob - r * 0.58f
        spark.strokeWidth = r * 0.09f
        for (i in 0 until 4) {
            val a = angle + i * (PI / 4).toFloat()
            val len = if (i % 2 == 0) r * 0.2f else r * 0.14f
            canvas.drawLine(sx - cos(a) * len, sy - sin(a) * len,
                sx + cos(a) * len, sy + sin(a) * len, spark)
        }

        postInvalidateDelayed(33)
    }
}
