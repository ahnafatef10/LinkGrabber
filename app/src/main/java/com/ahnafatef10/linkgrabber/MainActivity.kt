package com.ahnafatef10.linkgrabber

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.animation.AccelerateInterpolator
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private lateinit var countText: TextView
    private lateinit var statusText: TextView
    private lateinit var list: LinearLayout
    private lateinit var copyButton: TextView
    private lateinit var bubbleSwitch: Switch
    private var syncing = false
    private var firstShow = true
    private val prefListener =
        SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> refreshSwitch() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        firstShow = savedInstanceState == null
        window.statusBarColor = BACKGROUND
        window.navigationBarColor = BACKGROUND
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility =
            View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR

        val root = column().apply { setBackgroundColor(BACKGROUND) }
        root.addView(label("Link Grabber", 28f, INK, true))
        countText = label("", 14f, MUTED)
        root.addView(countText)

        val card = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(Color.WHITE)
            setPadding(dp(16), dp(14), dp(12), dp(14))
        }
        val texts = column()
        texts.addView(label("Floating button", 16f, INK, true))
        statusText = label("", 13f, MUTED)
        texts.addView(statusText)
        card.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))

        val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
        bubbleSwitch = Switch(this).apply {
            thumbTintList = ColorStateList(states, intArrayOf(ACCENT, Color.WHITE))
            trackTintList = ColorStateList(states, intArrayOf(ACCENT, MUTED))
            setOnCheckedChangeListener { _, on ->
                if (!syncing) {
                    BubblePrefs.set(this@MainActivity, on)
                    if (on && !serviceEnabled()) askAccessibility()
                    refreshSwitch()
                }
            }
        }
        card.addView(bubbleSwitch)
        root.addView(card, spaced(20))

        list = column()
        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(list)
        }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(16) })

        val actions = LinearLayout(this)
        val clearButton = button("Clear", DANGER, Color.WHITE) { clearAll() }
        copyButton = button("Copy all", Color.WHITE, ACCENT) { copyAll() }
        actions.addView(clearButton, LinearLayout.LayoutParams(0, dp(52), 1f).apply { marginEnd = dp(12) })
        actions.addView(copyButton, LinearLayout.LayoutParams(0, dp(52), 2f))
        root.addView(actions, spaced(12))

        setContentView(root)
        applySystemBarPadding(root)
        if (savedInstanceState == null) showSplash()
    }

    override fun onResume() {
        super.onResume()
        showList(firstShow)
        firstShow = false
        refreshSwitch()
        val prefs = BubblePrefs.prefs(this)
        prefs.registerOnSharedPreferenceChangeListener(prefListener)

        // Ask once, the first time the app is opened.
        if (!prefs.getBoolean("asked", false)) {
            prefs.edit().putBoolean("asked", true).apply()
            if (!serviceEnabled()) window.decorView.postDelayed({
                if (!isFinishing && !isDestroyed) askAccessibility()
            }, 1800)
        }
    }

    override fun onPause() {
        BubblePrefs.prefs(this).unregisterOnSharedPreferenceChangeListener(prefListener)
        super.onPause()
    }

    // ---- List and actions ----

    private fun showList(animate: Boolean = false) {
        val links = LinkStore.all(this)
        val perPlatform = links.groupingBy { it.platform }.eachCount()
        countText.text = if (links.isEmpty()) "Nothing saved yet" else {
            "${links.size} saved: " + perPlatform.entries.joinToString(", ") { "${it.value} ${it.key.label}" }
        }

        list.removeAllViews()
        if (links.isEmpty()) {
            list.addView(label("Tap the floating button over a video,\nor copy some links and tap Copy all.", 15f, MUTED).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(64), 0, 0)
            })
        }
        links.forEachIndexed { i, link ->
            val item = linkRow(link)
            list.addView(item, spaced(if (i == 0) 0 else 8))
            if (animate && i < 8) reveal(item, i * 40L)
        }
    }

    private fun linkRow(link: FoundLink): View {
        val (initial, color) = when (link.platform) {
            Platform.FACEBOOK -> "f" to 0xFF1877F2.toInt()
            Platform.INSTAGRAM -> "IG" to 0xFFD6336C.toInt()
            Platform.TIKTOK -> "TT" to INK
            Platform.YOUTUBE -> "▶" to 0xFFE62117.toInt()
        }
        var short = link.url.substringAfter("://").removePrefix("www.")
        if (link.platform != Platform.YOUTUBE) short = short.substringBefore('?')

        val item = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = tappable(Color.WHITE)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setOnClickListener {
                copy(link.url)
                if (Build.VERSION.SDK_INT < 33) toast("Link copied")
            }
        }
        item.addView(label(initial, 14f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER
            background = rounded(color)
        }, LinearLayout.LayoutParams(dp(40), dp(40)))

        val texts = column()
        texts.addView(label(link.platform.label, 15f, INK, true))
        texts.addView(label(short, 13f, MUTED).apply {
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.MIDDLE
        })
        item.addView(texts, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(12) })
        return item
    }

    /** Adds any links in the clipboard to the saved list, then copies the whole list. */
    private fun copyAll() {
        val clip = getSystemService(ClipboardManager::class.java).primaryClip
        // Skip our own earlier copy, otherwise cleared links would come back.
        if (clip != null && clip.description.label?.toString() != CLIP_LABEL) {
            for (i in 0 until clip.itemCount) {
                LinkStore.add(this, clip.getItemAt(i).coerceToText(this).toString())
            }
        }
        showList()
        val links = LinkStore.all(this)
        if (links.isEmpty()) {
            toast("No links to copy")
            return
        }
        copy(links.joinToString("\n") { it.url })
        copyButton.text = "Copied ✓"
        copyButton.postDelayed({ copyButton.text = "Copy all" }, 1500)
    }

    private fun copy(text: String) {
        getSystemService(ClipboardManager::class.java)
            .setPrimaryClip(ClipData.newPlainText(CLIP_LABEL, text))
    }

    private var clearing = false

    private fun clearAll() {
        if (clearing || LinkStore.all(this).isEmpty()) return
        clearing = true

        val scrolled = (list.parent as View).scrollY
        var order = 0
        var lastDelay = 0L
        for (i in 0 until list.childCount) {
            val item = list.getChildAt(i)
            // Cards leave one after another, starting from the first one on screen.
            val delay = if (item.bottom > scrolled) minOf(order++, 7) * 45L else 0L
            lastDelay = maxOf(lastDelay, delay)
            item.animate().translationX(list.width / 2f).alpha(0f)
                .setStartDelay(delay).setDuration(260)
                .setInterpolator(AccelerateInterpolator()).start()
        }

        list.postDelayed({
            LinkStore.clear(this)
            showList()
            clearing = false
            // Fade the empty message and header in, instead of popping.
            list.getChildAt(0)?.let { reveal(it, 0) }
            countText.alpha = 0f
            countText.animate().alpha(1f).setDuration(250).start()
        }, lastDelay + 260)
    }

    // ---- Floating button ----

    private fun serviceEnabled(): Boolean {
        val mine = ComponentName(this, GrabberService::class.java)
        return Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            .orEmpty().split(':').any { ComponentName.unflattenFromString(it) == mine }
    }

    private fun refreshSwitch() {
        val on = BubblePrefs.isOn(this) && serviceEnabled()
        syncing = true
        // Setting the same value again restarts the Switch animation, so only set changes.
        if (bubbleSwitch.isChecked != on) bubbleSwitch.isChecked = on
        syncing = false
        statusText.text = if (on) "On. Tap it over a video" else "Off"
    }

    private fun askAccessibility() {
        AlertDialog.Builder(this)
            .setTitle("Allow the floating button")
            .setMessage("Link Grabber needs Accessibility permission to press Share and Copy link for you. On the next screen, choose Link Grabber and turn it on.")
            .setPositiveButton("Open settings") { _, _ ->
                BubblePrefs.set(this, true)
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
            .setNegativeButton("Not now", null)
            .show()
    }

    // ---- UI helpers ----

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

    private fun spaced(top: Int) = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(top) }

    private fun label(value: String, size: Float, color: Int, bold: Boolean = false) =
        TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }

    private fun rounded(color: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(16).toFloat()
    }

    private fun tappable(color: Int) =
        RippleDrawable(ColorStateList.valueOf(0x33808080), rounded(color), null)

    @SuppressLint("ClickableViewAccessibility")
    private fun button(value: String, textColor: Int, fill: Int, onClick: () -> Unit) =
        label(value, 16f, textColor, true).apply {
            gravity = Gravity.CENTER
            background = tappable(fill)
            setOnClickListener { onClick() }
            setOnTouchListener { view, event ->
                val size = when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> 0.96f
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> 1f
                    else -> null
                }
                if (size != null) view.animate().scaleX(size).scaleY(size).setDuration(100).start()
                false
            }
        }

    private fun reveal(view: View, delay: Long) {
        view.alpha = 0f
        view.translationY = dp(16).toFloat()
        view.animate().alpha(1f).translationY(0f).setStartDelay(delay).setDuration(250).start()
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    private fun applySystemBarPadding(root: View) {
        val base = dp(20)
        root.setPadding(base, base, base, base)
        root.setOnApplyWindowInsetsListener { view, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val bars = insets.getInsets(
                    WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
                )
                view.setPadding(base + bars.left, base + bars.top, base + bars.right, base + bars.bottom)
            } else {
                @Suppress("DEPRECATION")
                view.setPadding(
                    base + insets.systemWindowInsetLeft, base + insets.systemWindowInsetTop,
                    base + insets.systemWindowInsetRight, base + insets.systemWindowInsetBottom
                )
            }
            insets
        }
    }

    private companion object {
        const val CLIP_LABEL = "Link Grabber"
        val BACKGROUND = 0xFFF4F5F8.toInt()
        val INK = 0xFF14161F.toInt()
        val MUTED = 0xFF8A8F9E.toInt()
        val ACCENT = 0xFF4F46E5.toInt()
        val DANGER = 0xFFD92D20.toInt()
    }
}