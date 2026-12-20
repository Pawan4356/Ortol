package com.music.ortol.shared.utils

/** Comment lines written into exported M3U files so a later reader can split "artist - title" labels without guessing. */
internal const val M3U_LITERAL_TITLE_COMMENT = "#ORTOL:TITLE-ONLY"
internal const val M3U_ARTIST_LENGTH_COMMENT_PREFIX = "#ORTOL:ARTIST-LENGTH:"
internal const val M3U_ARTIST_TITLE_SEPARATOR = " - "

internal object M3uLabels {
    fun splitDisplayLabel(
        label: String,
        artistLength: Int? = null,
    ): Pair<String, String> {
        val separator = M3U_ARTIST_TITLE_SEPARATOR
        if (artistLength != null && artistLength in 1 until label.length - separator.length &&
            label.startsWith(separator, startIndex = artistLength)
        ) {
            return label.substring(0, artistLength).trim() to label.substring(artistLength + separator.length).trim()
        }
        return splitOn(label, separator) ?: splitArtistAndTitle(label)
    }

    private fun splitArtistAndTitle(line: String): Pair<String, String> {
        val trimmed = line.trim()
        val byMatch = Regex("""^(?:["'“](.+?)["'”]|(.+?))\s+by\s+(.+)$""", RegexOption.IGNORE_CASE).find(trimmed)
        if (byMatch != null) {
            val title = (byMatch.groups[1]?.value ?: byMatch.groups[2]?.value).orEmpty().trim()
            val artist = byMatch.groups[3]?.value.orEmpty().trim()
            if (title.isNotBlank() && artist.isNotBlank()) return artist to title
        }
        for (separator in listOf(" - ", " – ", " — ", " : ", " | ")) {
            splitOn(trimmed, separator)?.let { return it }
        }
        return "" to trimmed.trim('"', '\'', '“', '”')
    }

    private fun splitOn(
        line: String,
        separator: String,
    ): Pair<String, String>? {
        val index = line.indexOf(separator)
        if (index <= 0 || index + separator.length >= line.length) return null
        return line.substring(0, index).trim().trim('"', '\'', '“', '”') to
            line.substring(index + separator.length).trim().trim('"', '\'', '“', '”')
    }
}
