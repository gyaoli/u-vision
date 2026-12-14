package com.example

import com.example.data.model.MediaFileKind
import com.example.data.model.MovieCategory
import com.example.data.usb.MediaFilenameParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaFilenameParserTest {

    @Test
    fun parse4kMovieFilenameExtractsTitleYearSpecsAndCategory() {
        val result = MediaFilenameParser.parseVideoMetadata(
            fileName = "Dune.Part.Two.2024.2160p.UHD.BluRay.HDR10+.HEVC.Atmos.mkv",
            folderPath = "USB_DRIVE/4K电影收藏",
            videoWidth = 3840,
            videoHeight = 2160,
            durationMs = 9_960_000L,
        )
        assertEquals("Dune Part Two", result.cleanTitle)
        assertEquals(2024, result.releaseYear)
        assertEquals("4K UHD · HDR10+", result.resolutionBadge)
        assertTrue(result.codecBadge.contains("MKV"))
        assertTrue(result.codecBadge.contains("HEVC"))
        assertTrue(result.codecBadge.contains("Atmos"))
        assertEquals(MovieCategory.MOVIE, result.movieCategory)
    }

    @Test
    fun parseChineseSeriesAndAnimeFoldersClassifiesCorrectly() {
        val series = MediaFilenameParser.parseVideoMetadata(
            fileName = "三体.2023.S01E05.1080p.WEB-DL.x264.mp4",
            folderPath = "U盘/热门剧集",
        )
        assertEquals("三体", series.cleanTitle)
        assertEquals("S01E05", series.seasonEpisodeTag)
        assertEquals(MovieCategory.SERIES, series.movieCategory)

        val anime = MediaFilenameParser.parseVideoMetadata(
            fileName = "[字幕组] 铃芽之旅 2022 1080p HEVC.mkv",
            folderPath = "U盘/动漫番剧",
        )
        assertEquals(MovieCategory.ANIME, anime.movieCategory)
        assertEquals(2022, anime.releaseYear)
    }

    @Test
    fun detectsFileKindsAndSidecarMatches() {
        assertEquals(MediaFileKind.VIDEO, MediaFilenameParser.detectFileKind("demo.mkv", null))
        assertEquals(MediaFileKind.SUBTITLE, MediaFilenameParser.detectFileKind("demo.chs.srt", null))
        assertEquals(MediaFileKind.AUDIO, MediaFilenameParser.detectFileKind("soundtrack.flac", null))
        assertTrue(MediaFilenameParser.isPosterImageCandidate("poster.jpg", "Interstellar"))
        assertTrue(MediaFilenameParser.isSidecarSubtitleMatch("Interstellar.chs.srt", "Interstellar"))
        assertFalse(MediaFilenameParser.isSidecarSubtitleMatch("OtherMovie.srt", "Interstellar"))
        assertEquals("1:05:09", MediaFilenameParser.formatDuration(3_909_000L))
    }

    @Test
    fun naturalNameComparatorSortsNumbersAndChineseNaturally() {
        val sorted = listOf("第10集", "第2集", "第1集", "4K 科幻大片", "宫崎骏与动漫", "高分剧情悬疑")
            .sortedWith(com.example.data.usb.NaturalNameComparator)
        assertEquals("4K 科幻大片", sorted.first())
        assertTrue(sorted.indexOf("第2集") < sorted.indexOf("第10集"))
        assertTrue(sorted.indexOf("高分剧情悬疑") < sorted.indexOf("宫崎骏与动漫"))
    }

    @Test
    fun extractsEpisodeCenterLabelAcrossAllNamingVariants() {
        assertEquals("第 01 集", MediaFilenameParser.extractEpisodeDisplayLabel("三体 第1级"))
        assertEquals("第 01 集", MediaFilenameParser.extractEpisodeDisplayLabel("三体 第01级"))
        assertEquals("第 01 集", MediaFilenameParser.extractEpisodeDisplayLabel("漫长的季节 第一级"))
        assertEquals("第 01 集", MediaFilenameParser.extractEpisodeDisplayLabel("繁花 01级"))
        assertEquals("第 01 集", MediaFilenameParser.extractEpisodeDisplayLabel("狂飙 1级"))
        assertEquals("第 01 集", MediaFilenameParser.extractEpisodeDisplayLabel("繁花 一级"))
        assertEquals("第 12 集", MediaFilenameParser.extractEpisodeDisplayLabel("漫长的季节 第十二集"))
        assertEquals("第 21 集", MediaFilenameParser.extractEpisodeDisplayLabel("琅琊榜 第二十一级"))
        assertEquals("第 105 集", MediaFilenameParser.extractEpisodeDisplayLabel("老友记 第一百零五集"))
        assertEquals("第 05 集", MediaFilenameParser.extractEpisodeDisplayLabel("三体", "三体.S01E05.2160p.mkv", "S01E05"))
        assertEquals("第 03 集", MediaFilenameParser.extractEpisodeDisplayLabel("庆余年", "庆余年.EP03.mp4"))

        // Standalone movies must not display an episode overlay
        assertEquals(null, MediaFilenameParser.extractEpisodeDisplayLabel("沙丘2", "沙丘2.2024.2160p.mkv"))
        assertEquals(null, MediaFilenameParser.extractEpisodeDisplayLabel("流浪地球2"))
        assertEquals(null, MediaFilenameParser.extractEpisodeDisplayLabel("超级战舰"))
        assertEquals(null, MediaFilenameParser.extractEpisodeDisplayLabel("一级方程式"))
    }
}
