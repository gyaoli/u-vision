package com.example.data.usb

import com.example.data.model.UsbMediaFile
import java.text.Collator
import java.util.Locale

/**
 * Fast local search matcher for Android TV remote queries.
 * Supports:
 * - Direct substring matching on displayTitle, originalFileName, folderName, seasonEpisodeTag, resolutionBadge
 * - Space-separated multi-token matching
 * - Chinese GB2312 / Collator-based Pinyin initial matching (e.g., "流浪地球" matches "lldq" or "LLDQ",
 *   "繁花" matches "fh", "庆余年" matches "qyn") so TV remote users can type initials or full keywords effortlessly.
 */
object MediaSearchMatcher {

    // Standard Chinese initial boundary characters in Pinyin alphabetical order (A..Z excluding I, U, V)
    private val PINYIN_BOUNDARY_CHARS = charArrayOf(
        '啊', '芭', '擦', '搭', '蛾', '发', '噶', '哈', '击', '喀', '垃', '妈',
        '拿', '哦', '啪', '期', '然', '撒', '塌', '挖', '昔', '压', '匝',
    )
    private val PINYIN_INITIAL_LETTERS = charArrayOf(
        'a', 'b', 'c', 'd', 'e', 'f', 'g', 'h', 'j', 'k', 'l', 'm',
        'n', 'o', 'p', 'q', 'r', 's', 't', 'w', 'x', 'y', 'z',
    )

    private val collator: Collator by lazy {
        Collator.getInstance(Locale.CHINA).apply {
            strength = Collator.PRIMARY
        }
    }

    fun matches(movie: UsbMediaFile, rawQuery: String): Boolean {
        val query = rawQuery.trim()
        if (query.isEmpty()) return true

        val tokens = query.lowercase(Locale.ROOT)
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() }
        if (tokens.isEmpty()) return true

        val episodeLabel = MediaFilenameParser.extractEpisodeDisplayLabel(
            displayTitle = movie.displayTitle,
            originalFileName = movie.originalFileName,
            seasonEpisodeTag = movie.seasonEpisodeTag,
        ).orEmpty()

        val combinedText = buildString {
            append(movie.displayTitle).append(' ')
            append(movie.originalFileName).append(' ')
            append(movie.folderName).append(' ')
            append(movie.seasonEpisodeTag.orEmpty()).append(' ')
            append(episodeLabel).append(' ')
            append(movie.resolutionBadge)
        }.lowercase(Locale.ROOT)

        val titleInitials by lazy { extractPinyinInitials(movie.displayTitle) }
        val fileInitials by lazy { extractPinyinInitials(movie.originalFileName) }
        val folderInitials by lazy { extractPinyinInitials(movie.folderName) }

        return tokens.all { token ->
            combinedText.contains(token) ||
                titleInitials.contains(token) ||
                fileInitials.contains(token) ||
                folderInitials.contains(token)
        }
    }

    /**
     * Extracts lowercase ASCII + Chinese Pinyin first-letter initials from a text string.
     * For example: "流浪地球2 (4K)" -> "lldq24k"
     */
    fun extractPinyinInitials(text: String): String {
        if (text.isBlank()) return ""
        val sb = StringBuilder(text.length)
        for (ch in text) {
            when {
                ch in 'a'..'z' || ch in '0'..'9' -> sb.append(ch)
                ch in 'A'..'Z' -> sb.append(ch.lowercaseChar())
                ch.code in 0x4E00..0x9FA5 -> {
                    val initial = mapChineseCharToInitial(ch)
                    if (initial != null) sb.append(initial)
                }
            }
        }
        return sb.toString()
    }

    private fun mapChineseCharToInitial(ch: Char): Char? {
        // Common polyphonic/high-frequency characters in movie/TV titles that Collator might edge-case
        when (ch) {
            '重', '传', '长' -> return 'c'
            '行' -> return 'x'
            '藏' -> return 'z'
            '大' -> return 'd'
            '第' -> return 'd'
            '集', '级' -> return 'j'
        }
        val target = ch.toString()
        if (collator.compare(target, PINYIN_BOUNDARY_CHARS[0].toString()) < 0) {
            return null
        }
        for (i in PINYIN_BOUNDARY_CHARS.indices.reversed()) {
            if (collator.compare(target, PINYIN_BOUNDARY_CHARS[i].toString()) >= 0) {
                return PINYIN_INITIAL_LETTERS[i]
            }
        }
        return null
    }
}
