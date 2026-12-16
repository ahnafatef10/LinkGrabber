package com.ahnafatef10.linkgrabber

enum class Platform(val label: String) {
    FACEBOOK("Facebook"),
    INSTAGRAM("Instagram"),
    TIKTOK("TikTok"),
    YOUTUBE("YouTube")
}

data class FoundLink(val url: String, val platform: Platform)

object LinkExtractor {

    // Matches links (with or without https://) for Facebook, Instagram, TikTok and YouTube,
    // including subdomains such as m.facebook.com, vm.tiktok.com, music.youtube.com,
    // and short domains: fb.watch, fb.com, instagr.am, youtu.be.
    // The lookbehind stops matches inside other words/domains (e.g. "notyoutube.com",
    // "a@youtube.com"); the lookaheads stop "youtube.com.evil.com".
    private val LINK_REGEX = Regex(
        """(?<![A-Za-z0-9@./\-])(?:https?://)?(?:[A-Za-z0-9\-]+\.)*(?:facebook\.com|fb\.watch|fb\.com|instagram\.com|instagr\.am|tiktok\.com|youtube\.com|youtu\.be)(?![A-Za-z0-9\-])(?!\.[A-Za-z0-9])(?::\d+)?(?:[/?#][^\s<>"']*)?""",
        RegexOption.IGNORE_CASE
    )

    private val TRAILING_PUNCTUATION = setOf('.', ',', ';', ':', '!', '?', ')', ']', '}', '\'', '"')

    // Characters that end the host part of a URL.
    private val AFTER_HOST = charArrayOf('/', '?', '#')

    /** Returns every matching link in [text], in order, without duplicates. */
    fun extract(text: String): List<FoundLink> {
        val seen = LinkedHashSet<String>()
        val result = ArrayList<FoundLink>()
        for (match in LINK_REGEX.findAll(text)) {
            val raw = match.value.dropLastWhile { it in TRAILING_PUNCTUATION }
            if (raw.isEmpty()) continue
            val url = normalize(raw)
            val platform = platformOf(url) ?: continue
            if (seen.add(url)) result.add(FoundLink(url, platform))
        }
        return result
    }

    /**
     * Adds https:// if it's missing and lowercases the scheme + host, which are case-insensitive.
     * The path and query are left alone: they are case-sensitive (e.g. YouTube video IDs).
     */
    private fun normalize(raw: String): String {
        val hasScheme = raw.startsWith("http://", ignoreCase = true) ||
                raw.startsWith("https://", ignoreCase = true)
        val withScheme = if (hasScheme) raw else "https://$raw"
        val hostStart = withScheme.indexOf("://") + 3
        val hostEnd = withScheme.indexOfAny(AFTER_HOST, hostStart).let {
            if (it == -1) withScheme.length else it
        }
        return withScheme.substring(0, hostEnd).lowercase() + withScheme.substring(hostEnd)
    }

    private fun platformOf(url: String): Platform? {
        val host = url.substringAfter("://")
            .substringBefore('/')
            .substringBefore('?')
            .substringBefore('#')
            .substringBefore(':')
            .lowercase()
        return when {
            host.isDomain("facebook.com") || host.isDomain("fb.watch") || host.isDomain("fb.com") -> Platform.FACEBOOK
            host.isDomain("instagram.com") || host.isDomain("instagr.am") -> Platform.INSTAGRAM
            host.isDomain("tiktok.com") -> Platform.TIKTOK
            host.isDomain("youtube.com") || host.isDomain("youtu.be") -> Platform.YOUTUBE
            else -> null
        }
    }

    private fun String.isDomain(domain: String) = this == domain || this.endsWith(".$domain")
}