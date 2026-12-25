package com.reshadsidiqi.lockflow

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import kotlin.math.hypot

/** 3x3 unlock pattern. Reports the touched dots as a string such as "0124". */
class PatternView(c: Context, private val done: (String) -> Unit) : View(c) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = StringBuilder()
    private var tx = 0f
    private var ty = 0f

    private fun center(i: Int) = (i + 0.5f) * width / 3f

    override fun onDraw(canvas: Canvas) {
        paint.color = 0xFF14B8A6.toInt()
        paint.strokeWidth = width / 60f
        for (k in path.indices) {
            val d = path[k] - '0'
            var toX = tx
            var toY = ty
            if (k + 1 < path.length) {
                val n = path[k + 1] - '0'
                toX = center(n % 3)
                toY = center(n / 3)
            }
            canvas.drawLine(center(d % 3), center(d / 3), toX, toY, paint)
        }
        for (d in 0..8) {
            val on = path.indexOf(d.toString()) >= 0
            paint.color = (if (on) 0xFF14B8A6 else 0xFF8392B0).toInt()
            canvas.drawCircle(center(d % 3), center(d / 3), width / (if (on) 24f else 36f), paint)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        tx = e.x
        ty = e.y
        if (e.action == MotionEvent.ACTION_DOWN) path.setLength(0)
        for (d in 0..8) {
            if (path.indexOf(d.toString()) < 0 && hypot(tx - center(d % 3), ty - center(d / 3)) < width / 9f) path.append(d)
        }
        if (e.action == MotionEvent.ACTION_UP || e.action == MotionEvent.ACTION_CANCEL) {
            val result = path.toString()
            path.setLength(0)
            if (e.action == MotionEvent.ACTION_UP && result.isNotEmpty()) done(result)
        }
        invalidate()
        return true
    }
}
