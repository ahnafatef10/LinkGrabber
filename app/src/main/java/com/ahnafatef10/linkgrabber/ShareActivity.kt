package com.ahnafatef10.linkgrabber

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast

/** Appears in the Share menu. Saves the link and closes, so you stay in TikTok/Instagram/etc. */
class ShareActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val text = intent?.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty()
        val message = when {
            LinkExtractor.extract(text).isEmpty() -> "No FB / IG / TikTok / YouTube link found"
            LinkStore.add(this, text) == 0 -> "Already saved"
            else -> "Saved (${LinkStore.all(this).size} in list)"
        }

        Toast.makeText(applicationContext, message, Toast.LENGTH_SHORT).show()
        finish()
    }
}

/** The saved link list. It stays on the phone until you tap Clear. */
object LinkStore {
    private const val KEY = "list"

    private fun prefs(context: Context) =
        context.getSharedPreferences("links", Context.MODE_PRIVATE)

    fun all(context: Context): List<FoundLink> =
        LinkExtractor.extract(prefs(context).getString(KEY, "").orEmpty())

    /** Adds the links found in [text] and returns how many were new. */
    fun add(context: Context, text: String): Int {
        val before = all(context)
        val merged = LinkExtractor.extract(before.joinToString("\n") { it.url } + "\n" + text)
        prefs(context).edit().putString(KEY, merged.joinToString("\n") { it.url }).apply()
        return merged.size - before.size
    }

    fun clear(context: Context) {
        prefs(context).edit().remove(KEY).apply()
    }
}
