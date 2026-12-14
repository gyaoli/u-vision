package com.example.data.usb

import com.example.data.model.MediaFileKind
import com.example.data.model.MovieCategory
import java.util.Locale

data class ParsedMediaMetadata(
    val cleanTitle: String,
    val releaseYear: Int?,
    val resolutionBadge: String,
    val codecBadge: String,
    val seasonEpisodeTag: String,
    val movieCategory: MovieCategory,
)

object MediaFilenameParser {

    private val videoExtensions = setOf(
        "mp4", "mkv", "avi", "mov", "wmv", "flv", "webm", "ts", "m2ts",
        "rmvb", "rm", "m4v", "3gp", "mpg", "mpeg", "vob", "iso", "f4v",
    )
    private val audioExtensions = setOf(
        "mp3", "flac", "wav", "aac", "ogg", "m4a", "wma", "opus", "ape", "dsf",
    )
    private val imageExtensions = setOf(
        "jpg", "jpeg", "png", "webp", "bmp", "gif", "heic",
    )
    private val subtitleExtensions = setOf(
        "srt", "ass", "ssa", "vtt", "sub", "idx", "sup",
    )
    private val documentExtensions = setOf(
        "pdf", "txt", "nfo", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "md",
    )

    private val yearRegex = Regex("""(?<!\d)(19[5-9]\d|20[0-3]\d)(?!\d)""")
    private val chineseNumeralChars = "零〇一二两三四五六七八九十百千"
    private val seasonEpisodeRegex = Regex(
        """(?i)(S\d{1,2}\s*[.\-_]?\s*E\d{1,3}|第\s*(?:\d{1,4}|[$chineseNumeralChars]{1,6})\s*[集级话回期]|(?<=^|[\s._\-\[\]()【】（）])\d{1,4}\s*[集级话回期](?=$|[\s._\-\[\]()【】（）,，])|EP\s*[.\-_]?\s*\d{1,4}|(?<![A-Z0-9])E\d{2,4}(?![A-Z0-9]))""",
    )
    private val episodeDiArabicRegex = Regex("""第\s*(\d{1,4})\s*[集级话回期]""")
    private val episodeDiChineseRegex = Regex("""第\s*([$chineseNumeralChars]{1,6})\s*[集级话回期]""")
    private val episodeBareArabicRegex = Regex("""(?<=^|[\s._\-\[\]()【】（）\u4E00-\u9FFF])(\d{1,4})\s*[集级话回期](?=$|[\s._\-\[\]()【】（）,，])""")
    private val episodeBareChineseRegex = Regex("""(?<=^|[\s._\-\[\]()【】（）])([$chineseNumeralChars]{1,6})\s*[集级话回期](?=$|[\s._\-\[\]()【】（）,，])""")
    private val episodeSeasonTagRegex = Regex("""(?i)S\d{1,2}\s*[.\-_]?\s*E(\d{1,4})""")
    private val episodeEpTagRegex = Regex("""(?i)(?:EP\s*[.\-_]?\s*|(?<![A-Z0-9])E)(\d{1,4})(?![A-Z0-9])""")
    private val bracketTagRegex = Regex("""[\[\(【（][^\]\)】）]*[\]\)】）]""")
    private val noiseTokensRegex = Regex(
        """(?i)\b(2160p|1080p|720p|480p|4k|uhd|hdr10\+?|hdr|dv|dolby\s*vision|bluray|blu-ray|bdrip|remux|web-dl|webdl|webrip|hdrip|dvdrip|hdtv|x265|x264|h\.?265|h\.?264|hevc|avc|av1|10bit|8bit|aac|ac3|dts-hd|dts|truehd|atmos|ddp5\.?1|dd5\.?1|flac|chs|cht|eng|multi|dual|sub|dub|complete|proper|repack|extended|uncut|directors?\.?cut|imax)\b""",
    )

    fun detectFileKind(fileName: String, mimeType: String?): MediaFileKind {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        if (ext in videoExtensions) return MediaFileKind.VIDEO
        if (ext in audioExtensions) return MediaFileKind.AUDIO
        if (ext in imageExtensions) return MediaFileKind.IMAGE
        if (ext in subtitleExtensions) return MediaFileKind.SUBTITLE
        if (ext in documentExtensions) return MediaFileKind.DOCUMENT

        val normalizedMime = mimeType.orEmpty().lowercase(Locale.ROOT)
        return when {
            normalizedMime.startsWith("video/") -> MediaFileKind.VIDEO
            normalizedMime.startsWith("audio/") -> MediaFileKind.AUDIO
            normalizedMime.startsWith("image/") -> MediaFileKind.IMAGE
            normalizedMime.startsWith("text/") || normalizedMime.contains("pdf") -> MediaFileKind.DOCUMENT
            else -> MediaFileKind.OTHER
        }
    }

    fun isPosterImageCandidate(fileName: String, videoStem: String): Boolean {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        if (ext !in imageExtensions) return false
        val stem = fileName.substringBeforeLast('.').lowercase(Locale.ROOT)
        val target = videoStem.lowercase(Locale.ROOT)
        return stem == target ||
            stem == "$target-poster" ||
            stem == "${target}_poster" ||
            stem == "poster" ||
            stem == "folder" ||
            stem == "cover" ||
            stem == "fanart"
    }

    fun isSidecarSubtitleMatch(fileName: String, videoStem: String): Boolean {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        if (ext !in subtitleExtensions) return false
        val stem = fileName.substringBeforeLast('.').lowercase(Locale.ROOT)
        val target = videoStem.lowercase(Locale.ROOT)
        return stem == target || stem.startsWith("$target.")
    }

    fun parseVideoMetadata(
        fileName: String,
        folderPath: String,
        videoWidth: Int = 0,
        videoHeight: Int = 0,
        durationMs: Long = 0L,
    ): ParsedMediaMetadata {
        val stem = fileName.substringBeforeLast('.')
        val normalized = stem.replace('.', ' ').replace('_', ' ').replace('-', ' ')
        val yearMatch = yearRegex.findAll(normalized).lastOrNull()
        val releaseYear = yearMatch?.value?.toIntOrNull()

        val seasonEpisodeMatch = seasonEpisodeRegex.find(stem)
        val seasonEpisodeTag = seasonEpisodeMatch?.value
            ?.replace(Regex("""\s+"""), "")
            ?.uppercase(Locale.ROOT)
            .orEmpty()

        val resolutionBadge = resolveResolutionBadge(stem, videoWidth, videoHeight)
        val codecBadge = resolveCodecBadge(stem, fileName)
        val category = classifyCategory(
            fileName = stem,
            folderPath = folderPath,
            seasonEpisodeTag = seasonEpisodeTag,
            durationMs = durationMs,
        )

        val cleanTitle = extractCleanTitle(
            stem = stem,
            releaseYear = releaseYear,
            seasonEpisode = seasonEpisodeMatch?.value,
        )

        return ParsedMediaMetadata(
            cleanTitle = cleanTitle,
            releaseYear = releaseYear,
            resolutionBadge = resolutionBadge,
            codecBadge = codecBadge,
            seasonEpisodeTag = seasonEpisodeTag,
            movieCategory = category,
        )
    }

    private fun resolveResolutionBadge(stem: String, width: Int, height: Int): String {
        val lower = stem.lowercase(Locale.ROOT)
        val base = when {
            width >= 3200 || height >= 1800 || lower.contains("2160") || lower.contains("4k") || lower.contains("uhd") -> "4K UHD"
            width >= 2200 || height >= 1200 || lower.contains("1440") || lower.contains("2k") -> "2K QHD"
            width >= 1600 || height >= 900 || lower.contains("1080") -> "1080P"
            width >= 1100 || height >= 600 || lower.contains("720") -> "720P"
            width > 0 && height > 0 -> "${width}×${height}"
            else -> "HD"
        }
        val dynamicRange = when {
            lower.contains("dolby vision") || lower.contains("dovi") || Regex("""(?i)\bdv\b""").containsMatchIn(lower) -> " · DV"
            lower.contains("hdr10+") -> " · HDR10+"
            lower.contains("hdr") -> " · HDR"
            else -> ""
        }
        return base + dynamicRange
    }

    private fun resolveCodecBadge(stem: String, fileName: String): String {
        val lower = stem.lowercase(Locale.ROOT)
        val container = fileName.substringAfterLast('.', "").uppercase(Locale.ROOT)
        val videoCodec = when {
            lower.contains("hevc") || lower.contains("x265") || lower.contains("h265") || lower.contains("h.265") -> "HEVC"
            lower.contains("av1") -> "AV1"
            lower.contains("x264") || lower.contains("h264") || lower.contains("h.264") || lower.contains("avc") -> "H.264"
            else -> ""
        }
        val audioCodec = when {
            lower.contains("atmos") -> "Atmos"
            lower.contains("truehd") -> "TrueHD"
            lower.contains("dts") -> "DTS"
            lower.contains("ddp") -> "DDP"
            else -> ""
        }
        return listOf(container, videoCodec, audioCodec)
            .filter { it.isNotBlank() }
            .joinToString(" · ")
    }

    private fun classifyCategory(
        fileName: String,
        folderPath: String,
        seasonEpisodeTag: String,
        durationMs: Long,
    ): MovieCategory {
        val combined = "$folderPath $fileName".lowercase(Locale.ROOT)
        return when {
            combined.contains("动漫") || combined.contains("动画") || combined.contains("番剧") ||
                combined.contains("anime") || combined.contains("cartoon") || combined.contains("ova") -> {
                MovieCategory.ANIME
            }
            combined.contains("纪录") || combined.contains("记录片") || combined.contains("自然") ||
                combined.contains("bbc") || combined.contains("discovery") ||
                combined.contains("documentary") || combined.contains("national geographic") -> {
                MovieCategory.DOCUMENTARY
            }
            seasonEpisodeTag.isNotBlank() || combined.contains("剧集") || combined.contains("电视剧") ||
                combined.contains("美剧") || combined.contains("韩剧") || combined.contains("日剧") ||
                combined.contains("连续剧") || combined.contains("series") || combined.contains("season") ||
                combined.contains("tv show") -> {
                MovieCategory.SERIES
            }
            durationMs in 1L..25 * 60 * 1000L && combined.contains("短片") -> MovieCategory.MOVIE
            else -> MovieCategory.MOVIE
        }
    }

    private fun extractCleanTitle(
        stem: String,
        releaseYear: Int?,
        seasonEpisode: String?,
    ): String {
        var candidate = stem
        if (releaseYear != null) {
            val yearIdx = candidate.indexOf(releaseYear.toString())
            if (yearIdx >= 2) {
                candidate = candidate.substring(0, yearIdx)
            }
        }
        if (!seasonEpisode.isNullOrBlank()) {
            val epIdx = candidate.indexOf(seasonEpisode, ignoreCase = true)
            if (epIdx >= 2) {
                candidate = candidate.substring(0, epIdx)
            }
        }
        candidate = bracketTagRegex.replace(candidate, " ")
        candidate = candidate.replace('.', ' ').replace('_', ' ').replace('-', ' ')
        candidate = noiseTokensRegex.replace(candidate, " ")
        candidate = candidate.replace(Regex("""\s+"""), " ").trim()

        return if (candidate.length >= 2) {
            candidate
        } else {
            stem.replace('.', ' ').replace('_', ' ').replace(Regex("""\s+"""), " ").trim().ifBlank { stem }
        }
    }

    /**
     * Extracts a normalized centered cover label (e.g. "第 01 集") from diverse episode naming styles:
     * "xxx 第1级", "xxx 第01级", "xxx 第一级", "xxx 01级", "xxx 1级", "xxx 第12集", "xxx.S01E05.mkv", etc.
     * Returns null for standalone movies with no episode indicator.
     */
    fun extractEpisodeDisplayLabel(
        displayTitle: String,
        originalFileName: String = "",
        seasonEpisodeTag: String = "",
    ): String? {
        val number = extractEpisodeNumber(displayTitle)
            ?: extractEpisodeNumber(originalFileName.substringBeforeLast('.'))
            ?: extractEpisodeNumber(seasonEpisodeTag)
            ?: return null
        val formatted = if (number < 10) String.format(Locale.US, "%02d", number) else number.toString()
        return "第 $formatted 集"
    }

    fun extractEpisodeNumber(text: String): Int? {
        if (text.isBlank()) return null

        episodeDiArabicRegex.find(text)?.groupValues?.getOrNull(1)?.toIntOrNull()
            ?.takeIf { it > 0 }?.let { return it }

        episodeDiChineseRegex.find(text)?.groupValues?.getOrNull(1)
            ?.let(::parseChineseNumeral)?.let { return it }

        episodeBareArabicRegex.find(text)?.groupValues?.getOrNull(1)?.toIntOrNull()
            ?.takeIf { it > 0 }?.let { return it }

        episodeBareChineseRegex.find(text)?.groupValues?.getOrNull(1)
            ?.let(::parseChineseNumeral)?.let { return it }

        episodeSeasonTagRegex.find(text)?.groupValues?.getOrNull(1)?.toIntOrNull()
            ?.takeIf { it > 0 }?.let { return it }

        episodeEpTagRegex.find(text)?.groupValues?.getOrNull(1)?.toIntOrNull()
            ?.takeIf { it > 0 }?.let { return it }

        return null
    }

    internal fun parseChineseNumeral(raw: String): Int? {
        val s = raw.trim()
        if (s.isEmpty()) return null
        val digitMap = mapOf(
            '零' to 0, '〇' to 0,
            '一' to 1, '二' to 2, '两' to 2, '三' to 3, '四' to 4,
            '五' to 5, '六' to 6, '七' to 7, '八' to 8, '九' to 9,
        )
        if (s.none { it == '十' || it == '百' || it == '千' }) {
            var acc = 0
            for (ch in s) {
                val d = digitMap[ch] ?: return null
                acc = acc * 10 + d
            }
            return acc.takeIf { it > 0 }
        }
        var total = 0
        var currentDigit = 0
        var hasDigit = false
        for (ch in s) {
            when (ch) {
                '千' -> {
                    total += (if (hasDigit) currentDigit else 1) * 1000
                    currentDigit = 0
                    hasDigit = false
                }
                '百' -> {
                    total += (if (hasDigit) currentDigit else 1) * 100
                    currentDigit = 0
                    hasDigit = false
                }
                '十' -> {
                    total += (if (hasDigit) currentDigit else 1) * 10
                    currentDigit = 0
                    hasDigit = false
                }
                else -> {
                    val d = digitMap[ch] ?: return null
                    currentDigit = d
                    hasDigit = true
                }
            }
        }
        if (hasDigit) total += currentDigit
        return total.takeIf { it > 0 }
    }

    fun formatDuration(durationMs: Long): String {
        if (durationMs <= 0L) return "--:--"
        val totalSeconds = durationMs / 1000L
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    fun formatFileSize(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        val kb = bytes / 1024.0
        val mb = kb / 1024.0
        val gb = mb / 1024.0
        return when {
            gb >= 1.0 -> String.format(Locale.US, "%.2f GB", gb)
            mb >= 1.0 -> String.format(Locale.US, "%.1f MB", mb)
            kb >= 1.0 -> String.format(Locale.US, "%.0f KB", kb)
            else -> "$bytes B"
        }
    }
}
