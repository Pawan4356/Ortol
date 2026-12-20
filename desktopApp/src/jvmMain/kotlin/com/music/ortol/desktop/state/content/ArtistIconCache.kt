/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.ortol.desktop.state.content

import java.util.LinkedHashMap

/** Recently resolved artist icon URLs, keyed by artist ID (or name when there is no ID). */
object ArtistIconCache {
    val entries =
        object : LinkedHashMap<String, String>(16, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>): Boolean = size > 30
        }
}
