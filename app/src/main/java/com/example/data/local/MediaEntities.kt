package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.data.model.AuthorizedRoot
import com.example.data.model.MediaFileKind
import com.example.data.model.MovieCategory
import com.example.data.model.UsbMediaFile

@Entity(tableName = "authorized_roots")
data class AuthorizedRootEntity(
    @PrimaryKey val uriString: String,
    val displayName: String,
    val addedAt: Long,
    val lastScannedAt: Long,
    val totalFiles: Int,
    val totalVideos: Int,
) {
    fun toModel(): AuthorizedRoot = AuthorizedRoot(
        uriString = uriString,
        displayName = displayName,
        addedAt = addedAt,
        lastScannedAt = lastScannedAt,
        totalFiles = totalFiles,
        totalVideos = totalVideos,
    )
}

@Entity(tableName = "usb_media_files")
data class MediaFileEntity(
    @PrimaryKey val uriString: String,
    val rootUriString: String,
    val driveLabel: String,
    val originalFileName: String,
    val displayTitle: String,
    val folderPath: String,
    val folderName: String,
    val fileKind: String,
    val movieCategory: String,
    val mimeType: String,
    val fileSizeBytes: Long,
    val lastModified: Long,
    val durationMs: Long,
    val videoWidth: Int,
    val videoHeight: Int,
    val releaseYear: Int?,
    val resolutionBadge: String,
    val codecBadge: String,
    val seasonEpisodeTag: String,
    val posterPath: String?,
    val sidecarSubtitleUri: String?,
    val lastPositionMs: Long,
    val lastPlayedAt: Long,
) {
    fun toModel(): UsbMediaFile = UsbMediaFile(
        uriString = uriString,
        rootUriString = rootUriString,
        driveLabel = driveLabel,
        originalFileName = originalFileName,
        displayTitle = displayTitle,
        folderPath = folderPath,
        folderName = folderName,
        fileKind = runCatching { MediaFileKind.valueOf(fileKind) }.getOrDefault(MediaFileKind.OTHER),
        movieCategory = runCatching { MovieCategory.valueOf(movieCategory) }.getOrDefault(MovieCategory.MOVIE),
        mimeType = mimeType,
        fileSizeBytes = fileSizeBytes,
        lastModified = lastModified,
        durationMs = durationMs,
        videoWidth = videoWidth,
        videoHeight = videoHeight,
        releaseYear = releaseYear,
        resolutionBadge = resolutionBadge,
        codecBadge = codecBadge,
        seasonEpisodeTag = seasonEpisodeTag,
        posterPath = posterPath,
        sidecarSubtitleUri = sidecarSubtitleUri,
        lastPositionMs = lastPositionMs,
        lastPlayedAt = lastPlayedAt,
    )

    companion object {
        fun fromModel(model: UsbMediaFile): MediaFileEntity = MediaFileEntity(
            uriString = model.uriString,
            rootUriString = model.rootUriString,
            driveLabel = model.driveLabel,
            originalFileName = model.originalFileName,
            displayTitle = model.displayTitle,
            folderPath = model.folderPath,
            folderName = model.folderName,
            fileKind = model.fileKind.name,
            movieCategory = model.movieCategory.name,
            mimeType = model.mimeType,
            fileSizeBytes = model.fileSizeBytes,
            lastModified = model.lastModified,
            durationMs = model.durationMs,
            videoWidth = model.videoWidth,
            videoHeight = model.videoHeight,
            releaseYear = model.releaseYear,
            resolutionBadge = model.resolutionBadge,
            codecBadge = model.codecBadge,
            seasonEpisodeTag = model.seasonEpisodeTag,
            posterPath = model.posterPath,
            sidecarSubtitleUri = model.sidecarSubtitleUri,
            lastPositionMs = model.lastPositionMs,
            lastPlayedAt = model.lastPlayedAt,
        )
    }
}
