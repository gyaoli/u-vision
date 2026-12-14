package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

data class ProbedMetadataUpdate(
    val uriString: String,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val resolutionBadge: String,
    val posterPath: String?,
)

@Dao
interface MediaDao {
    @Query("SELECT * FROM authorized_roots ORDER BY addedAt DESC")
    fun observeAuthorizedRoots(): Flow<List<AuthorizedRootEntity>>

    @Query("SELECT * FROM authorized_roots ORDER BY addedAt DESC")
    suspend fun getAuthorizedRootsSnapshot(): List<AuthorizedRootEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRoot(root: AuthorizedRootEntity)

    @Query("DELETE FROM authorized_roots WHERE uriString = :uriString")
    suspend fun deleteRoot(uriString: String)

    @Query("SELECT * FROM usb_media_files ORDER BY folderPath ASC, displayTitle ASC")
    fun observeAllMediaFiles(): Flow<List<MediaFileEntity>>

    @Query("SELECT * FROM usb_media_files WHERE rootUriString = :rootUriString")
    suspend fun getMediaFilesForRoot(rootUriString: String): List<MediaFileEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMediaFiles(items: List<MediaFileEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMediaFile(item: MediaFileEntity)

    @Query("DELETE FROM usb_media_files WHERE rootUriString = :rootUriString")
    suspend fun deleteMediaFilesForRoot(rootUriString: String)

    @Query(
        "UPDATE usb_media_files " +
            "SET lastPositionMs = :positionMs, " +
            "durationMs = CASE WHEN :durationMs > 0 THEN :durationMs ELSE durationMs END, " +
            "lastPlayedAt = :playedAt " +
            "WHERE uriString = :uriString",
    )
    suspend fun updatePlaybackProgress(uriString: String, positionMs: Long, durationMs: Long, playedAt: Long)

    @Query(
        "UPDATE usb_media_files " +
            "SET durationMs = CASE WHEN :durationMs > 0 THEN :durationMs ELSE durationMs END, " +
            "videoWidth = CASE WHEN :width > 0 THEN :width ELSE videoWidth END, " +
            "videoHeight = CASE WHEN :height > 0 THEN :height ELSE videoHeight END, " +
            "resolutionBadge = CASE WHEN :resolutionBadge != '' THEN :resolutionBadge ELSE resolutionBadge END, " +
            "posterPath = COALESCE(:posterPath, posterPath) " +
            "WHERE uriString = :uriString",
    )
    suspend fun updateProbedVideoMetadata(
        uriString: String,
        durationMs: Long,
        width: Int,
        height: Int,
        resolutionBadge: String,
        posterPath: String?,
    )

    @Transaction
    suspend fun updateProbedVideoMetadataBatch(updates: List<ProbedMetadataUpdate>) {
        for (u in updates) {
            updateProbedVideoMetadata(
                uriString = u.uriString,
                durationMs = u.durationMs,
                width = u.width,
                height = u.height,
                resolutionBadge = u.resolutionBadge,
                posterPath = u.posterPath,
            )
        }
    }

    @Transaction
    suspend fun replaceMediaForRoot(root: AuthorizedRootEntity, items: List<MediaFileEntity>) {
        val existingProgress = getMediaFilesForRoot(root.uriString).associateBy { it.uriString }
        val mergedItems = items.map { item ->
            val old = existingProgress[item.uriString]
            if (old != null) {
                item.copy(
                    durationMs = if (item.durationMs > 0L) item.durationMs else old.durationMs,
                    lastPositionMs = old.lastPositionMs,
                    lastPlayedAt = old.lastPlayedAt,
                    posterPath = item.posterPath ?: old.posterPath,
                )
            } else {
                item
            }
        }
        upsertRoot(root)
        deleteMediaFilesForRoot(root.uriString)
        if (mergedItems.isNotEmpty()) {
            upsertMediaFiles(mergedItems)
        }
    }
}
