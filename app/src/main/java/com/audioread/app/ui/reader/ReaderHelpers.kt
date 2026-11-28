package com.audioread.app.ui.reader

import com.audioread.app.data.parser.EpubTocItem
import com.audioread.app.data.prefs.ReaderTheme
import com.audioread.app.data.prefs.UserPreferences

/**
 * Resolves the effective [ReaderTheme] honoring the Auto Day/Night toggle when active.
 */
fun resolveEffectiveReaderTheme(
    preferences: UserPreferences,
    systemInDark: Boolean
): ReaderTheme {
    return if (preferences.readerAutoDayNight) {
        if (systemInDark) preferences.readerNightTheme else preferences.readerDayTheme
    } else {
        preferences.readerTheme
    }
}

/**
 * Chromium fires a non-fatal ResizeObserver loop window error when dynamic reader overlays
 * trigger a synchronous re-layout inside foliate-js. It is safe to ignore per the W3C spec.
 */
fun isBenignWebViewError(message: String?): Boolean {
    if (message.isNullOrBlank()) return false
    val lower = message.lowercase()
    return lower.contains("resizeobserver loop") ||
        lower.contains("resizeobserver loop limit exceeded")
}

/**
 * Estimates a 1-based book-wide page number for a TOC item from its spine [sectionFraction]
 * and foliate-js [pageTotal]. Returns 0 when an estimate is unavailable.
 */
fun estimateTocPageNumber(sectionFraction: Float, pageTotal: Int): Int {
    if (pageTotal <= 0 || !sectionFraction.isFinite() || sectionFraction < 0f) return 0
    return ((sectionFraction.coerceIn(0f, 1f) * pageTotal).toInt() + 1).coerceIn(1, pageTotal)
}

/**
 * Finds the best-matching active TOC index by exact href first, fragment-stripped href second,
 * and last-preceding spine fraction third. Returns -1 when [toc] is empty or nothing matches.
 */
fun findActiveTocIndex(
    toc: List<EpubTocItem>,
    currentHref: String,
    currentFraction: Float
): Int {
    if (toc.isEmpty()) return -1
    if (currentHref.isNotBlank()) {
        val exact = toc.indexOfFirst { it.href == currentHref }
        if (exact >= 0) return exact

        val cleanTarget = currentHref.substringBefore('#')
        if (cleanTarget.isNotBlank()) {
            val byFile = toc.indexOfFirst { it.href.substringBefore('#') == cleanTarget }
            if (byFile >= 0) return byFile
        }
    }
    var bestIdx = -1
    for (i in toc.indices) {
        val secFrac = toc[i].sectionFraction
        if (secFrac >= 0f && secFrac <= currentFraction + 0.0005f) {
            bestIdx = i
        }
    }
    return bestIdx
}
