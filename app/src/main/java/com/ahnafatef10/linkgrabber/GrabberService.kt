package com.ahnafatef10.linkgrabber

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.SharedPreferences
import android.animation.ValueAnimator
import android.graphics.Color
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.animation.DecelerateInterpolator
import android.widget.LinearLayout
import android.widget.FrameLayout
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.animation.AccelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.ProgressBar
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.TextView
import android.widget.Toast
import kotlin.math.abs

/** Remembers whether the floating button is switched on. */
object BubblePrefs {
    fun prefs(c: Context): SharedPreferences = c.getSharedPreferences("bubble", Context.MODE_PRIVATE)
    fun isOn(c: Context) = prefs(c).getBoolean("on", true)
    fun set(c: Context, on: Boolean) = prefs(c).edit().putBoolean("on", on).apply()
}

private val INDIGO = 0xFF4F46E5.toInt()
private val VIOLET = 0xFF8B5CF6.toInt()

/** Floating button. On tap it presses Share, then Copy link, and saves the link. */
class GrabberService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())
    private val wm by lazy { getSystemService(WindowManager::class.java) }
    private lateinit var params: WindowManager.LayoutParams
    private var bubble: FrameLayout? = null
    private var busy = false

    private var cover: FrameLayout? = null
    private var target: FrameLayout? = null
    private var showResult: ((Boolean, String) -> Unit)? = null
    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> sync() }

    override fun onServiceConnected() {
        BubblePrefs.prefs(this).registerOnSharedPreferenceChangeListener(prefListener)
        sync()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

    override fun onInterrupt() {}

    override fun onDestroy() {
        BubblePrefs.prefs(this).unregisterOnSharedPreferenceChangeListener(prefListener)
        handler.removeCallbacksAndMessages(null)
        listOfNotNull(bubble, cover, target).forEach { wm.removeView(it) }
        bubble = null
        cover = null
        target = null
        super.onDestroy()
    }

    // ---- Floating button ----

    private fun sync() {
        if (BubblePrefs.isOn(this)) {
            if (bubble == null) addBubble()
        } else removeBubble()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun overlay(width: Int, height: Int, extra: Int = 0) = WindowManager.LayoutParams(
        width,
        height,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or extra,
        PixelFormat.TRANSLUCENT
    )

    private fun oval(from: Int, to: Int) =
        GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(from, to)).apply {
            shape = GradientDrawable.OVAL
            setStroke(dp(1), 0x40FFFFFF)
        }

    private fun label(value: String, size: Float, color: Int = Color.WHITE) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
        gravity = Gravity.CENTER
    }

    /** A round gradient badge with a soft shadow. */
    private fun disc(content: View, inner: Int, from: Int, to: Int) = FrameLayout(this).apply {
        background = oval(from, to)
        elevation = dp(6).toFloat()
        addView(content, FrameLayout.LayoutParams(inner, inner, Gravity.CENTER))
    }

    /** Chain link icon, drawn on a 24-unit grid. */
    private fun linkIcon() = object : View(this) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.2f
            strokeCap = Paint.Cap.ROUND
            color = Color.WHITE
        }
        private val path = Path().apply {
            moveTo(-2f, -5f)
            lineTo(-5f, -5f)
            arcTo(RectF(-10f, -5f, 0f, 5f), 270f, -180f)
            lineTo(-2f, 5f)
            moveTo(2f, -5f)
            lineTo(5f, -5f)
            arcTo(RectF(0f, -5f, 10f, 5f), 270f, 180f)
            lineTo(2f, 5f)
            moveTo(-4f, 0f)
            lineTo(4f, 0f)
        }

        override fun onDraw(canvas: Canvas) {
            canvas.translate(width / 2f, height / 2f)
            canvas.rotate(-45f)
            canvas.scale(width / 24f, width / 24f)
            canvas.drawPath(path, paint)
        }
    }

    // Only the child is ever animated. The window itself stays still, which avoids glitches.
    private fun attach(child: View, size: Int, place: WindowManager.LayoutParams) =
        FrameLayout(this).apply {
            addView(child, FrameLayout.LayoutParams(size, size, Gravity.CENTER))
            wm.addView(this, place)
        }

    private fun dismiss(root: FrameLayout, toScale: Float) {
        root.getChildAt(0).animate().alpha(0f).scaleX(toScale).scaleY(toScale)
            .setInterpolator(AccelerateInterpolator()).setDuration(180)
            // Wait for the invisible last frame to be drawn before removing the window.
            .withEndAction { root.postDelayed({ wm.removeView(root) }, 50) }
            .start()
    }

    private fun scale(view: View, to: Float) {
        view.animate().scaleX(to).scaleY(to).setDuration(220)
            .setInterpolator(OvershootInterpolator()).start()
    }

    private fun addBubble() {
        params = overlay(dp(72), dp(72), WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL)
        params.gravity = Gravity.TOP or Gravity.START
        params.y = resources.displayMetrics.heightPixels / 3

        val face = disc(linkIcon(), dp(30), VIOLET, INDIGO)
        face.scaleX = 0f
        face.scaleY = 0f
        val view = attach(face, dp(56), params)
        view.setOnClickListener { grab() }
        view.setOnTouchListener(dragListener())
        bubble = view
        scale(face, 1f)
    }

    private fun removeBubble() {
        val view = bubble ?: return
        bubble = null
        handler.removeCallbacksAndMessages(null)
        busy = false
        hideCover()
        hideTarget()
        dismiss(view, 0.3f)
    }

    private fun vibrate() {
        val vibrator = getSystemService(Vibrator::class.java) ?: return
        if (Build.VERSION.SDK_INT >= 26) {
            vibrator.vibrate(VibrationEffect.createOneShot(30, VibrationEffect.DEFAULT_AMPLITUDE))
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(30)
        }
    }

    private fun showTarget() {
        val face = disc(label("✕", 22f), -1, 0xF23A3A46.toInt(), 0xF217171D.toInt())
        val place = overlay(dp(88), dp(88), WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
        place.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        place.y = dp(52)
        face.alpha = 0f
        face.translationY = dp(12).toFloat()
        target = attach(face, dp(64), place)
        face.animate().alpha(1f).translationY(0f).setDuration(180)
            .setInterpolator(DecelerateInterpolator()).start()
    }

    private fun hideTarget() {
        target?.let { dismiss(it, 0.3f) }
        target = null
    }

    private fun isOverTarget(x: Float, y: Float): Boolean {
        val metrics = resources.displayMetrics
        return y > metrics.heightPixels - dp(180) && abs(x - metrics.widthPixels / 2) < dp(80)
    }

    private fun snapToEdge(view: View) {
        val max = resources.displayMetrics.widthPixels - view.width
        val end = if (params.x > max / 2) max else 0
        ValueAnimator.ofInt(params.x, end).apply {
            duration = 250
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                if (bubble === view) {
                    params.x = it.animatedValue as Int
                    wm.updateViewLayout(view, params)
                }
            }
            start()
        }
    }

    private fun dragListener() = object : View.OnTouchListener {
        private val slop = ViewConfiguration.get(this@GrabberService).scaledTouchSlop
        private var downX = 0f
        private var downY = 0f
        private var startX = 0
        private var startY = 0
        private var dragged = false
        private var over = false

        override fun onTouch(view: View, event: MotionEvent): Boolean {
            if (view !== bubble) return true
            val face = (view as FrameLayout).getChildAt(0)
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    startX = params.x
                    startY = params.y
                    dragged = false
                    over = false
                    vibrate()
                    scale(face, 0.9f)
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    if (!dragged && (abs(dx) > slop || abs(dy) > slop)) {
                        dragged = true
                        showTarget()
                    }
                    if (dragged) {
                        params.x = startX + dx.toInt()
                        params.y = startY + dy.toInt()
                        wm.updateViewLayout(view, params)
                        val now = isOverTarget(event.rawX, event.rawY)
                        if (now != over) {
                            over = now
                            target?.getChildAt(0)?.let {
                                it.background = if (now) oval(0xFFEF4444.toInt(), 0xFFB91C1C.toInt())
                                else oval(0xF23A3A46.toInt(), 0xF217171D.toInt())
                                scale(it, if (now) 1.2f else 1f)
                            }
                            if (now) vibrate()
                        }
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val released = event.action == MotionEvent.ACTION_UP
                    if (released && over) {
                        flyIntoTarget(view)
                    } else {
                        scale(face, 1f)
                        hideTarget()
                        if (dragged) snapToEdge(view) else if (released) view.performClick()
                    }
                }
            }
            return true
        }
    }

    /** Slides the button into the middle of the cross, then turns it off. */
    private fun flyIntoTarget(view: View) {
        val goal = target ?: return
        val from = IntArray(2).also { view.getLocationOnScreen(it) }
        val to = IntArray(2).also { goal.getLocationOnScreen(it) }
        val dx = to[0] + goal.width / 2 - from[0] - view.width / 2
        val dy = to[1] + goal.height / 2 - from[1] - view.height / 2
        val startX = params.x
        val startY = params.y
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 160
            addUpdateListener {
                if (bubble === view) {
                    val f = it.animatedValue as Float
                    params.x = startX + (dx * f).toInt()
                    params.y = startY + (dy * f).toInt()
                    wm.updateViewLayout(view, params)
                }
            }
            start()
        }
        handler.postDelayed({
            BubblePrefs.set(this, false)
            toast("Floating button off. Turn it on in the app.")
        }, 170)
    }

    // ---- Cover that hides the share menu ----

    private fun showCover() {
        val icon = FrameLayout(this)
        val spinner = ProgressBar(this).apply { indeterminateTintList = ColorStateList.valueOf(VIOLET) }
        icon.addView(spinner, FrameLayout.LayoutParams(-1, -1))
        icon.addView(disc(linkIcon(), dp(26), VIOLET, INDIGO),
            FrameLayout.LayoutParams(dp(50), dp(50), Gravity.CENTER))

        val title = label("Grabbing link", 18f, 0xFF14161F.toInt())
        title.paint.isFakeBoldText = true
        val detail = label("This only takes a moment", 14f, 0xFF8A8F9E.toInt())

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(28), dp(24), dp(24))
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = dp(28).toFloat()
            }
            elevation = dp(16).toFloat()
            addView(icon, LinearLayout.LayoutParams(dp(72), dp(72)))
            addView(title, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(18) })
            addView(detail, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
        }
        val back = FrameLayout(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0xFF1E1B4B.toInt(), 0xFF0B0A18.toInt()))
            addView(card, FrameLayout.LayoutParams(dp(260), -2, Gravity.CENTER))
            alpha = 0f
        }
        // Not touchable, so our taps go through to the app underneath.
        cover = attach(back, -1, overlay(-1, -1,
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS))
        back.animate().alpha(1f).setDuration(160).start()
        card.scaleX = 0.9f
        card.scaleY = 0.9f
        scale(card, 1f)

        showResult = { ok, message ->
            val mark = disc(label(if (ok) "✓" else "!", 30f), -1,
                (if (ok) 0xFF22C55E else 0xFFEF4444).toInt(),
                (if (ok) 0xFF15803D else 0xFFB91C1C).toInt())
            icon.removeAllViews()
            icon.addView(mark, FrameLayout.LayoutParams(dp(64), dp(64), Gravity.CENTER))
            mark.scaleX = 0f
            mark.scaleY = 0f
            scale(mark, 1f)
            title.text = message
            detail.text = if (ok) "Back to your video" else "Please try again"
        }
    }

    private fun hideCover() {
        cover?.let { dismiss(it, 1f) }
        cover = null
        showResult = null
    }

    // ---- Grabbing the link ----

    private fun grab() {
        if (busy) return

        val apps = otherWindows().filter { it.packageName?.toString() in APPS }
        if (apps.isEmpty()) {
            toast("Open TikTok, Instagram, Facebook or YouTube first")
            return
        }

        // Share menu already open?
        val copy = find(otherWindows(), COPY_LINK)
        val share = if (copy == null) find(apps, SHARE) else null
        if (copy == null && share == null) {
            toast("No Share button found here")
            return
        }

        busy = true
        showCover()
        handler.postDelayed({
            if (copy != null) {
                copyAndSave(copy)
            } else if (share != null) {
                click(share)
                waitForCopyLink(12)
            }
        }, 160)
    }

    private fun waitForCopyLink(triesLeft: Int) {
        handler.postDelayed({
            val copy = find(otherWindows(), COPY_LINK)
            when {
                copy != null -> copyAndSave(copy)
                triesLeft > 1 -> waitForCopyLink(triesLeft - 1)
                else -> {
                    performGlobalAction(GLOBAL_ACTION_BACK)
                    done("Couldn't find Copy link")
                }
            }
        }, 300)
    }

    private fun copyAndSave(button: AccessibilityNodeInfo) {
        // Blank the clipboard first, so an old link can't be saved by mistake.
        getSystemService(ClipboardManager::class.java)
            .setPrimaryClip(ClipData.newPlainText("", ""))
        click(button)
        readClipboard(5)
    }

    /**
     * Android only lets the focused app read the clipboard, so the button takes
     * focus for a moment, reads, and gives it back.
     */
    private fun readClipboard(triesLeft: Int) {
        handler.postDelayed({
            setFocusable(true)
            handler.postDelayed({
                val clipboard = getSystemService(ClipboardManager::class.java)
                val clip = clipboard.primaryClip
                val text = if (clip != null && clip.itemCount > 0) {
                    clip.getItemAt(0).coerceToText(this).toString()
                } else {
                    ""
                }
                val found = LinkExtractor.extract(text).isNotEmpty()
                if (found) {
                    // Labelled as ours, so "Copy all" won't re-add it after Clear.
                    clipboard.setPrimaryClip(ClipData.newPlainText("Link Grabber", text))
                }
                setFocusable(false)

                if (!found && triesLeft > 1) {
                    readClipboard(triesLeft - 1)
                } else {
                    val message = when {
                        !found -> "No link was copied"
                        LinkStore.add(this, text) == 0 -> "Already saved"
                        else -> "Saved (${LinkStore.all(this).size} in list)"
                    }
                    closeShareMenu(3) { done(message) }
                }
            }, 250)
        }, 500)
    }

    /** Presses Back only while "Copy link" is still showing, so it won't leave the video. */
    private fun closeShareMenu(triesLeft: Int, then: () -> Unit) {
        handler.postDelayed({
            if (triesLeft > 0 && find(otherWindows(), COPY_LINK) != null) {
                performGlobalAction(GLOBAL_ACTION_BACK)
                closeShareMenu(triesLeft - 1, then)
            } else {
                then()
            }
        }, 600)
    }

    private fun setFocusable(focusable: Boolean) {
        val view = bubble ?: return
        params.flags = if (focusable) {
            params.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
        } else {
            params.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        }
        wm.updateViewLayout(view, params)
    }

    // ---- Screen helpers ----

    /** Root of every window on screen except our own. */
    private fun otherWindows(): List<AccessibilityNodeInfo> =
        windows.mapNotNull { it.root }.filter { it.packageName?.toString() != packageName }

    /** The visible item whose label matches, closest to the middle of the screen. */
    private fun find(roots: List<AccessibilityNodeInfo>, label: Regex): AccessibilityNodeInfo? {
        val middle = resources.displayMetrics.heightPixels / 2
        val queue = ArrayDeque(roots)
        val box = Rect()
        var best: AccessibilityNodeInfo? = null
        var bestDistance = Int.MAX_VALUE

        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            for (i in 0 until node.childCount) node.getChild(i)?.let { queue.add(it) }

            val names = listOfNotNull(node.contentDescription, node.text)
            if (!node.isVisibleToUser || names.none { label.containsMatchIn(it) }) continue

            node.getBoundsInScreen(box)
            val distance = abs(box.centerY() - middle)
            if (distance < bestDistance) {
                best = node
                bestDistance = distance
            }
        }
        return best
    }

    /** Clicks the item or a close parent; if neither works, taps its position. */
    private fun click(node: AccessibilityNodeInfo) {
        var target: AccessibilityNodeInfo? = node
        var steps = 0
        while (target != null && !target.isClickable && steps < 3) {
            target = target.parent
            steps++
        }
        if (target != null && target.isClickable &&
            target.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        ) return

        val box = Rect()
        node.getBoundsInScreen(box)
        val path = Path()
        path.moveTo(box.exactCenterX(), box.exactCenterY())
        val tap = GestureDescription.StrokeDescription(path, 0, 50)
        dispatchGesture(GestureDescription.Builder().addStroke(tap).build(), null, null)
    }

    private fun done(message: String) {
        val ok = message.startsWith("Saved") || message == "Already saved"
        showResult?.invoke(ok, message)
        vibrate()
        handler.postDelayed({
            busy = false
            hideCover()
        }, if (ok) 700L else 1400L)
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    private companion object {
        val APPS = setOf(
            "com.zhiliaoapp.musically",   // TikTok
            "com.ss.android.ugc.trill",   // TikTok (Asia)
            "com.instagram.android",
            "com.facebook.katana",
            "com.google.android.youtube"
        )

        // These match the English button labels.
        val SHARE = Regex("^\\s*(share|send post)\\b", RegexOption.IGNORE_CASE)
        val COPY_LINK = Regex("copy link|^copy$", RegexOption.IGNORE_CASE)
    }
}