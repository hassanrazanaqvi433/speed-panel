package com.asbar.speedpanel

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View

class Gauge(context: Context, private val unit: String, private val max: Float) : View(context) {
    var value: Float? = null
        set(v) { field = v; invalidate() }
    var accent = Color.GREEN
        set(c) { field = c; invalidate() }

    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }

    override fun onDraw(canvas: Canvas) {
        val size = minOf(width, height).toFloat()
        val x = width / 2f
        val y = height / 2f
        val r = size * 0.42f
        arc.strokeWidth = size * 0.07f
        arc.color = Color.argb(60, 160, 170, 190)
        canvas.drawArc(x - r, y - r, x + r, y + r, 135f, 270f, false, arc)
        arc.color = accent
        val part = ((value ?: 0f) / max).coerceIn(0f, 1f)
        canvas.drawArc(x - r, y - r, x + r, y + r, 135f, 270f * part, false, arc)
        text.color = Color.WHITE
        text.textSize = size * 0.24f
        canvas.drawText(value?.toInt()?.toString() ?: "--", x, y + size * 0.06f, text)
        text.color = Color.LTGRAY
        text.textSize = size * 0.09f
        canvas.drawText(unit, x, y + size * 0.22f, text)
    }
}
