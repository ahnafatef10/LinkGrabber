package com.ahnafatef10.linkgrabber

import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.View
import android.view.ViewGroup
import android.view.animation.LinearInterpolator

private val TOP = 0xFF4F46E5.toInt()
private val BOTTOM = 0xFF2A2080.toInt()

/** Covers the screen with the animated logo, then fades away to show the app. */
@Suppress("DEPRECATION")
fun Activity.showSplash() {
    val oldStatus = window.statusBarColor
    val oldNav = window.navigationBarColor
    val oldFlags = window.decorView.systemUiVisibility
    window.statusBarColor = TOP
    window.navigationBarColor = BOTTOM
    window.decorView.systemUiVisibility = 0

    val root = findViewById<ViewGroup>(android.R.id.content)
    val splash = SplashView(this)
    splash.isClickable = true
    splash.elevation = 100f
    root.addView(splash, ViewGroup.LayoutParams(-1, -1))

    ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 1300
        interpolator = LinearInterpolator()
        addUpdateListener { splash.progress = it.animatedValue as Float }
        start()
    }
    splash.postDelayed({
        window.statusBarColor = oldStatus
        window.navigationBarColor = oldNav
        window.decorView.systemUiVisibility = oldFlags
        splash.animate().alpha(0f).scaleX(1.1f).scaleY(1.1f).setDuration(350)
            .withEndAction { root.removeView(splash) }.start()
    }, 1400)
}

private class SplashView(context: Context) : View(context) {
    var progress = 0f
        set(value) {
            field = value
            invalidate()
        }

    private val dp = resources.displayMetrics.density
    private val bg = Paint()
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = -1
        strokeWidth = 2.2f
    }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = -1
        strokeWidth = 2 * dp
    }
    private val words = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = -1
        textAlign = Paint.Align.CENTER
        textSize = 26 * dp
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val left = Path().apply {
        moveTo(-2f, -5f)
        lineTo(-5f, -5f)
        arcTo(RectF(-10f, -5f, 0f, 5f), 270f, -180f)
        lineTo(-2f, 5f)
    }
    private val right = Path().apply {
        moveTo(2f, -5f)
        lineTo(5f, -5f)
        arcTo(RectF(0f, -5f, 10f, 5f), 270f, 180f)
        lineTo(2f, 5f)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        bg.shader = LinearGradient(0f, 0f, 0f, h.toFloat(), TOP, BOTTOM, Shader.TileMode.CLAMP)
    }

    /** How far one part of the animation is (0 to 1), slowing down at the end. */
    private fun step(from: Float, to: Float): Float {
        val left = 1f - ((progress - from) / (to - from)).coerceIn(0f, 1f)
        return 1f - left * left * left
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawPaint(bg)
        val x = width / 2f
        val y = height / 2f - 24 * dp

        // A ripple when the two halves meet.
        val ripple = step(0.3f, 0.85f)
        if (ripple > 0f) {
            ring.alpha = ((1f - ripple) * 120).toInt()
            canvas.drawCircle(x, y, (44 + 80 * ripple) * dp, ring)
        }

        val join = step(0f, 0.45f)
        val gap = (1f - join) * 16f
        pen.alpha = (join * 255).toInt()
        canvas.save()
        canvas.translate(x, y)
        canvas.rotate(-45f)
        canvas.scale(4.5f * dp, 4.5f * dp)
        canvas.save()
        canvas.translate(-gap, 0f)
        canvas.drawPath(left, pen)
        canvas.restore()
        canvas.save()
        canvas.translate(gap, 0f)
        canvas.drawPath(right, pen)
        canvas.restore()
        val bar = step(0.35f, 0.6f)
        if (bar > 0f) canvas.drawLine(-4f * bar, 0f, 4f * bar, 0f, pen)
        canvas.restore()

        val title = step(0.45f, 0.85f)
        words.alpha = (title * 255).toInt()
        canvas.drawText("Link Grabber", x, y + (110 + 18 * (1f - title)) * dp, words)
    }
}
