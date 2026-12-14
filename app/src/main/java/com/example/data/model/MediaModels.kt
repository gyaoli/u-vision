package com.example.data.model

enum class MediaFileKind(val label: String) {
    VIDEO("视频电影"),
    AUDIO("音频"),
    IMAGE("图片"),
    SUBTITLE("字幕"),
    DOCUMENT("文档"),
    OTHER("其他文件"),
}

enum class MovieCategory(val label: String) {
    ALL("全部影片"),
    MOVIE("电影"),
    SERIES("剧集"),
    ANIME("动漫"),
    DOCUMENTARY("纪录片"),
    UHD("4K 臻享"),
    RECENT("继续观看"),
}

data class UsbDriveInfo(
    val id: String,
    val label: String,
    val uuid: String?,
    val state: String,
    val isMounted: Boolean,
    val isRemovable: Boolean,
    val directoryPath: String?,
    val canDirectRead: Boolean,
)

data class AuthorizedRoot(
    val uriString: String,
    val displayName: String,
    val addedAt: Long,
    val lastScannedAt: Long,
    val totalFiles: Int,
    val totalVideos: Int,
)

data class UsbMediaFile(
    val uriString: String,
    val rootUriString: String,
    val driveLabel: String,
    val originalFileName: String,
    val displayTitle: String,
    val folderPath: String,
    val folderName: String,
    val fileKind: MediaFileKind,
    val movieCategory: MovieCategory,
    val mimeType: String,
    val fileSizeBytes: Long,
    val lastModified: Long,
    val durationMs: Long = 0L,
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
    val releaseYear: Int? = null,
    val resolutionBadge: String = "",
    val codecBadge: String = "",
    val seasonEpisodeTag: String = "",
    val posterPath: String? = null,
    val sidecarSubtitleUri: String? = null,
    val lastPositionMs: Long = 0L,
    val lastPlayedAt: Long = 0L,
) {
    val isVideo: Boolean get() = fileKind == MediaFileKind.VIDEO
    val isUhd: Boolean
        get() = videoWidth >= 3200 || videoHeight >= 1800 ||
            resolutionBadge.contains("4K", ignoreCase = true) ||
            resolutionBadge.contains("2160", ignoreCase = true)

    val playbackProgressFraction: Float
        get() = if (durationMs > 0L && lastPositionMs > 0L) {
            (lastPositionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }

    /** True when the user has started watching a movie/episode and has not yet finished it (< 97%). */
    val isPartiallyWatched: Boolean
        get() = durationMs > 0L && lastPositionMs >= 3_000L && playbackProgressFraction < 0.97f

    /** Whole percentage (1..99) representing unfinished watch progress; 0 if unwatched or completed. */
    val playbackProgressPercent: Int
        get() = if (isPartiallyWatched) {
            (playbackProgressFraction * 100f).toInt().coerceIn(1, 99)
        } else {
            0
        }

    val hasResumePoint: Boolean
        get() = lastPositionMs >= 3_000L && (durationMs <= 0L || playbackProgressFraction < 0.97f)
}

data class FolderCategoryGroup(
    val folderKey: String,
    val driveLabel: String,
    val folderName: String,
    val relativePath: String,
    val items: List<UsbMediaFile>,
) {
    val videoItems: List<UsbMediaFile> get() = items.filter { it.isVideo }
    val videoCount: Int get() = videoItems.size
    val totalFileCount: Int get() = items.size
    val totalSizeBytes: Long get() = items.sumOf { it.fileSizeBytes }
    val coverPosterPath: String?
        get() = videoItems.firstOrNull { !it.posterPath.isNullOrBlank() }?.posterPath
            ?: items.firstOrNull { it.fileKind == MediaFileKind.IMAGE }?.uriString
}

data class ScanProgress(
    val isScanning: Boolean = false,
    val scannedFiles: Int = 0,
    val parsedVideos: Int = 0,
    val currentFolder: String = "",
)

enum class AspectResizeMode(val label: String) {
    FIT("适应屏幕"),
    FILL("全屏裁剪"),
    ZOOM("拉伸填充"),
}

enum class PlayerPicturePreset(
    val id: String,
    val label: String,
    val overlayArgb: Long,
) {
    ORIGINAL("original", "原画", 0x00000000L),
    CINEMA_SOFT("cinema_soft", "影院柔和", 0x3B0A0D14L),
    EYE_WARM("eye_warm", "护眼暖色", 0x47281605L),
    NIGHT_DIM("night_dim", "夜间低亮", 0x6605070CL);

    companion object {
        fun fromId(id: String?): PlayerPicturePreset =
            entries.firstOrNull { it.id == id } ?: ORIGINAL
    }
}
