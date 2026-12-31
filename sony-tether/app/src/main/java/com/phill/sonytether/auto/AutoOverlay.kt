package com.phill.sonytether.auto

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.view.MotionEvent
import android.view.View
import com.phill.sonytether.Palette
import kotlin.math.hypot

/**
 * Por cima da prévia: a zona (o que fica fora escurece), a linha com as alças A e B, a seta do
 * sentido, as pessoas vistas (caixa, número e confiança) e o tamanho mínimo. No modo de ajuste
 * dá para arrastar as pontas da linha, a linha inteira e os cantos da zona.
 */
class AutoOverlay(context: Context) : View(context) {
    var settings = AutoSettings()
        set(value) { field = value; invalidate() }
    var boxes: List<Pair<Box, Int>> = emptyList()
        set(value) { field = value; invalidate() }
    var editing = false
        set(value) { field = value; invalidate() }
    var onChange: ((AutoSettings) -> Unit)? = null
    private var flash = 0
    private var flashUntil = 0L

    private val density = resources.displayMetrics.density
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Palette.GOLD; strokeWidth = 4 * density; style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val handle = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Palette.GOLD }
    private val shade = Paint().apply { color = 0x88000000.toInt() }
    private val zone = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xCCFFFFFF.toInt(); strokeWidth = 1.5f * density; style = Paint.Style.STROKE
        pathEffect = DashPathEffect(floatArrayOf(8 * density, 6 * density), 0f)
    }
    private val box = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 2.5f * density; style = Paint.Style.STROKE }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 13 * density; isFakeBoldText = true }
    private val arrow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Palette.GOLD; style = Paint.Style.FILL }
    private val flashPaint = Paint()

    /** Pisca a tela: branco no disparo, azul no disparo de teste. */
    fun flash(test: Boolean) {
        flash = if (test) 0x553D8BFF else 0x66FFFFFF
        flashUntil = System.currentTimeMillis() + 160
        invalidate()
        postDelayed({ invalidate() }, 180)
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val s = settings
        val z = s.zone
        // Fora da zona: escuro.
        canvas.drawRect(0f, 0f, w, z.top * h, shade)
        canvas.drawRect(0f, z.bottom * h, w, h, shade)
        canvas.drawRect(0f, z.top * h, z.left * w, z.bottom * h, shade)
        canvas.drawRect(z.right * w, z.top * h, w, z.bottom * h, shade)
        if (z != Zone.ALL || editing) canvas.drawRect(z.left * w, z.top * h, z.right * w, z.bottom * h, zone)
        // Pessoas.
        for ((b, id) in boxes) {
            val ok = b.height >= s.minHeight && b.confidence >= s.minConfidence && z.contains(b.cx, b.cy)
            box.color = if (ok) Palette.GREEN else 0xAAB0B0B0.toInt()
            label.color = box.color
            canvas.drawRect(b.left * w, b.top * h, b.right * w, b.bottom * h, box)
            canvas.drawText("#$id ${(b.confidence * 100).toInt()}%", b.left * w + 4 * density, b.top * h - 6 * density, label)
            // O ponto que cruza a linha: os pés (corrida) ou o centro do corpo (salto).
            canvas.drawCircle(b.cx * w, (if (s.feet) b.bottom else b.cy) * h, 4 * density, box)
        }
        // Linha, alças e sentido.
        val l = s.line
        canvas.drawLine(l.ax * w, l.ay * h, l.bx * w, l.by * h, line)
        val r = (if (editing) 12 else 6) * density
        canvas.drawCircle(l.ax * w, l.ay * h, r, handle)
        canvas.drawCircle(l.bx * w, l.by * h, r, handle)
        label.color = Palette.BACKGROUND
        if (editing) {
            canvas.drawText("A", l.ax * w - 4 * density, l.ay * h + 5 * density, label)
            canvas.drawText("B", l.bx * w - 4 * density, l.by * h + 5 * density, label)
        }
        val mx = (l.ax + l.bx) / 2 * w
        val my = (l.ay + l.by) / 2 * h
        val dx = (l.bx - l.ax) * w
        val dy = (l.by - l.ay) * h
        val len = hypot(dx, dy).coerceAtLeast(1f)
        // Normal para o lado da "ida" (lado −1 de Line.side).
        val nx = dy / len
        val ny = -dx / len
        if (s.direction != Direction.BACKWARD) drawArrow(canvas, mx, my, nx, ny)
        if (s.direction != Direction.FORWARD) drawArrow(canvas, mx, my, -nx, -ny)
        // Tamanho mínimo: barra na borda esquerda.
        box.color = 0xCCFFFFFF.toInt()
        val barTop = h * (1 - s.minHeight) / 2
        canvas.drawLine(10 * density, barTop, 10 * density, barTop + s.minHeight * h, box)
        if (System.currentTimeMillis() < flashUntil) {
            flashPaint.color = flash
            canvas.drawRect(0f, 0f, w, h, flashPaint)
        }
    }

    private fun drawArrow(canvas: Canvas, mx: Float, my: Float, nx: Float, ny: Float) {
        val d = 34 * density
        val tipX = mx + nx * d
        val tipY = my + ny * d
        val baseX = mx + nx * d * 0.45f
        val baseY = my + ny * d * 0.45f
        val px = -ny * 11 * density
        val py = nx * 11 * density
        canvas.drawPath(Path().apply {
            moveTo(tipX, tipY)
            lineTo(baseX + px, baseY + py)
            lineTo(baseX - px, baseY - py)
            close()
        }, arrow)
    }

    private var drag = -1
    private var lastX = 0f
    private var lastY = 0f

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!editing) return false
        val x = (e.x / width).coerceIn(0f, 1f)
        val y = (e.y / height).coerceIn(0f, 1f)
        val s = settings
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val l = s.line
                val z = s.zone
                val near = 40 * density
                fun d(px: Float, py: Float) = hypot((px - x) * width, (py - y) * height)
                val candidates = listOf(
                    0 to d(l.ax, l.ay), 1 to d(l.bx, l.by),
                    3 to d(z.left, z.top), 4 to d(z.right, z.top), 5 to d(z.left, z.bottom), 6 to d(z.right, z.bottom),
                    2 to AutoEngine.distance(l, x, y) * minOf(width, height),
                )
                drag = candidates.filter { it.second <= near }.minByOrNull { it.second }?.first ?: -1
                lastX = x
                lastY = y
                return drag >= 0
            }
            MotionEvent.ACTION_MOVE -> {
                if (drag < 0) return false
                val l = s.line
                val z = s.zone
                val ddx = x - lastX
                val ddy = y - lastY
                lastX = x
                lastY = y
                settings = when (drag) {
                    0 -> s.copy(line = l.copy(ax = x, ay = y))
                    1 -> s.copy(line = l.copy(bx = x, by = y))
                    2 -> s.copy(line = Line((l.ax + ddx).coerceIn(0f, 1f), (l.ay + ddy).coerceIn(0f, 1f), (l.bx + ddx).coerceIn(0f, 1f), (l.by + ddy).coerceIn(0f, 1f)))
                    3 -> s.copy(zone = z.copy(left = minOf(x, z.right - 0.1f), top = minOf(y, z.bottom - 0.1f)))
                    4 -> s.copy(zone = z.copy(right = maxOf(x, z.left + 0.1f), top = minOf(y, z.bottom - 0.1f)))
                    5 -> s.copy(zone = z.copy(left = minOf(x, z.right - 0.1f), bottom = maxOf(y, z.top + 0.1f)))
                    else -> s.copy(zone = z.copy(right = maxOf(x, z.left + 0.1f), bottom = maxOf(y, z.top + 0.1f)))
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (drag >= 0) onChange?.invoke(settings)
                drag = -1
                return true
            }
        }
        return false
    }
}
