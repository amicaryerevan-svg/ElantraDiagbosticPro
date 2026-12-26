package com.elantradiagnostic.pro

import androidx.media3.common.MediaItem
import java.text.Normalizer
import java.util.Locale

/** Matches voice-search requests against metadata in the local audio library. */
internal object LocalMediaSearch {
    fun bestMatch(items: List<MediaItem>, query: String): MediaItem? {
        val normalizedQuery = normalize(query)
        if (items.isEmpty()) return null
        if (normalizedQuery.isEmpty()) return items.first()

        val tokens = normalizedQuery.split(Regex("\\s+")).filter(String::isNotBlank)
        return items.mapNotNull { item ->
            val title = normalize(item.mediaMetadata.title?.toString().orEmpty())
            val artist = normalize(item.mediaMetadata.artist?.toString().orEmpty())
            val album = normalize(item.mediaMetadata.albumTitle?.toString().orEmpty())
            val searchable = listOf(title, artist, album).filter(String::isNotEmpty)
            if (searchable.isEmpty() || !tokens.all { token -> searchable.any { token in it } }) {
                return@mapNotNull null
            }

            val score = when {
                title == normalizedQuery -> 100
                title.startsWith(normalizedQuery) -> 80
                title.contains(normalizedQuery) -> 70
                artist == normalizedQuery -> 60
                album == normalizedQuery -> 50
                else -> 10
            }
            score to item
        }.maxByOrNull { it.first }?.second
    }

    /**
     * NFKC also expands compatibility letter forms such as Armenian և,
     * allowing uppercase multi-letter spellings (ԵՎ) to match metadata.
     * Combining marks are retained; stripping them would corrupt some scripts.
     */
    private fun normalize(value: String): String =
        Normalizer.normalize(value, Normalizer.Form.NFKC)
            .lowercase(Locale.ROOT)
            .trim()
            .replace(Regex("\\s+"), " ")
}
