package com.Hrshd1eux.filemanager.feature.viewer.unified.model

/**
 * Represents a single matching substring occurrence inside previewed text lines.
 */
data class TextSearchMatch(
    val lineIndex: Int,
    val start: Int,
    val endExclusive: Int
)

/**
 * Pure Kotlin substring matcher for ARCA's text reader preview.
 */
object TextSearchMatcher {

    fun findMatches(
        lines: List<String>,
        query: String,
        caseSensitive: Boolean = false
    ): List<TextSearchMatch> {
        if (query.isEmpty() || lines.isEmpty()) return emptyList()

        val matches = mutableListOf<TextSearchMatch>()
        val step = query.length
        for (lineIndex in lines.indices) {
            val line = lines[lineIndex]
            var searchFrom = 0
            while (searchFrom <= line.length - step) {
                val found = line.indexOf(query, startIndex = searchFrom, ignoreCase = !caseSensitive)
                if (found < 0) break
                val end = found + step
                matches.add(
                    TextSearchMatch(
                        lineIndex = lineIndex,
                        start = found,
                        endExclusive = end
                    )
                )
                searchFrom = end
            }
        }
        return matches
    }
}
