package com.example.data.usb

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.media.ThumbnailUtils
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Size
import android.webkit.MimeTypeMap
import androidx.documentfile.provider.DocumentFile
import com.example.data.model.MediaFileKind
import com.example.data.model.MovieCategory
import com.example.data.model.ScanProgress
import com.example.data.model.UsbDriveInfo
import com.example.data.model.UsbMediaFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.Locale

class UsbMediaScanner(private val context: Context) {

    private val posterCacheDir: File by lazy {
        File(context.cacheDir, "usb_posters").apply { mkdirs() }
    }

    /**
     * Direct, zero-picker recursive filesystem scanner for mounted USB drives on Android TV.
     */
    suspend fun scanDirectDirectory(
        rootDir: File,
        driveLabel: String,
        rootKey: String,
        onProgress: (ScanProgress) -> Unit,
    ): List<UsbMediaFile> = withContext(Dispatchers.IO) {
        val exists = rootDir.exists()
        val canRead = rootDir.canRead()
        val topChildren = runCatching { rootDir.listFiles() }.getOrNull()
        UsbDiagnosticLogger.log(
            "SCAN_DIR",
            "path=${rootDir.absolutePath} exists=$exists canRead=$canRead children=${topChildren?.size}",
        )
        if (!exists || !rootDir.isDirectory || !canRead) {
            return@withContext emptyList()
        }

        val results = mutableListOf<UsbMediaFile>()
        var scannedFiles = 0
        var parsedVideos = 0

        fun walkFileDirectory(directory: File, relativeFolderPath: String, depth: Int) {
            if (depth > MAX_SCAN_DEPTH) return
            val children = runCatching { directory.listFiles() }.getOrNull() ?: return
            val filesInDir = children.filter { it.isFile }
            val subDirs = children.filter { it.isDirectory && !shouldSkipDirectory(it.name) }

            val folderDisplayName = if (relativeFolderPath.isBlank()) {
                driveLabel
            } else {
                relativeFolderPath.substringAfterLast('/')
            }
            val fullFolderPath = if (relativeFolderPath.isBlank()) {
                driveLabel
            } else {
                "$driveLabel/$relativeFolderPath"
            }

            onProgress(
                ScanProgress(
                    isScanning = true,
                    scannedFiles = scannedFiles,
                    parsedVideos = parsedVideos,
                    currentFolder = fullFolderPath,
                ),
            )

            val imageCandidates = filesInDir.filter { file ->
                MediaFilenameParser.detectFileKind(file.name, guessMimeType(file.name)) == MediaFileKind.IMAGE
            }
            val subtitleCandidates = filesInDir.filter { file ->
                MediaFilenameParser.detectFileKind(file.name, guessMimeType(file.name)) == MediaFileKind.SUBTITLE
            }

            for (file in filesInDir) {
                val fileName = file.name
                if (fileName.startsWith(".") || fileName.startsWith("._")) continue

                scannedFiles++
                val mimeType = guessMimeType(fileName)
                val fileKind = MediaFilenameParser.detectFileKind(fileName, mimeType)
                val fileUri = Uri.fromFile(file)
                val fileSize = runCatching { file.length() }.getOrDefault(0L)
                val lastModified = runCatching { file.lastModified() }.getOrDefault(0L)

                if (fileKind == MediaFileKind.VIDEO) {
                    parsedVideos++
                    val stem = fileName.substringBeforeLast('.')
                    val sidecarPoster = imageCandidates.firstOrNull { img ->
                        MediaFilenameParser.isPosterImageCandidate(img.name, stem)
                    }?.absolutePath
                    val sidecarSubtitle = subtitleCandidates.firstOrNull { sub ->
                        MediaFilenameParser.isSidecarSubtitleMatch(sub.name, stem)
                    }?.let { Uri.fromFile(it).toString() }

                    val probed = probeVideoFile(
                        file = file,
                        extractFrame = sidecarPoster == null,
                    )
                    val parsed = MediaFilenameParser.parseVideoMetadata(
                        fileName = fileName,
                        folderPath = fullFolderPath,
                        videoWidth = probed.width,
                        videoHeight = probed.height,
                        durationMs = probed.durationMs,
                    )

                    results += UsbMediaFile(
                        uriString = fileUri.toString(),
                        rootUriString = rootKey,
                        driveLabel = driveLabel,
                        originalFileName = fileName,
                        displayTitle = parsed.cleanTitle,
                        folderPath = fullFolderPath,
                        folderName = folderDisplayName,
                        fileKind = MediaFileKind.VIDEO,
                        movieCategory = parsed.movieCategory,
                        mimeType = mimeType.ifBlank { "video/*" },
                        fileSizeBytes = fileSize,
                        lastModified = lastModified,
                        durationMs = probed.durationMs,
                        videoWidth = probed.width,
                        videoHeight = probed.height,
                        releaseYear = parsed.releaseYear,
                        resolutionBadge = parsed.resolutionBadge,
                        codecBadge = parsed.codecBadge,
                        seasonEpisodeTag = parsed.seasonEpisodeTag,
                        posterPath = sidecarPoster ?: probed.thumbnailPath,
                        sidecarSubtitleUri = sidecarSubtitle,
                    )

                    onProgress(
                        ScanProgress(
                            isScanning = true,
                            scannedFiles = scannedFiles,
                            parsedVideos = parsedVideos,
                            currentFolder = fullFolderPath,
                        ),
                    )
                } else {
                    results += UsbMediaFile(
                        uriString = fileUri.toString(),
                        rootUriString = rootKey,
                        driveLabel = driveLabel,
                        originalFileName = fileName,
                        displayTitle = fileName.substringBeforeLast('.').ifBlank { fileName },
                        folderPath = fullFolderPath,
                        folderName = folderDisplayName,
                        fileKind = fileKind,
                        movieCategory = MovieCategory.ALL,
                        mimeType = mimeType,
                        fileSizeBytes = fileSize,
                        lastModified = lastModified,
                        posterPath = if (fileKind == MediaFileKind.IMAGE) file.absolutePath else null,
                    )
                }
            }

            for (subDir in subDirs) {
                val nextPath = if (relativeFolderPath.isBlank()) subDir.name else "$relativeFolderPath/${subDir.name}"
                walkFileDirectory(subDir, nextPath, depth + 1)
            }
        }

        walkFileDirectory(rootDir, "", 0)
        results
    }

    /**
     * SAF DocumentFile tree scanner (kept for user-added custom folders / OEM fallback).
     */
    suspend fun scanDocumentTree(
        rootUri: Uri,
        onProgress: (ScanProgress) -> Unit,
    ): Pair<String, List<UsbMediaFile>> = withContext(Dispatchers.IO) {
        val rootDoc = DocumentFile.fromTreeUri(context, rootUri)
            ?: return@withContext Pair("外接 U 盘", emptyList())

        val driveLabel = rootDoc.name?.takeIf { it.isNotBlank() } ?: "外接 U 盘"
        val results = mutableListOf<UsbMediaFile>()
        var scannedFiles = 0
        var parsedVideos = 0

        fun walkDirectory(directory: DocumentFile, relativeFolderPath: String, depth: Int) {
            if (depth > MAX_SCAN_DEPTH) return
            val children = runCatching { directory.listFiles() }.getOrDefault(emptyArray())
            val filesInDir = children.filter { it.isFile }
            val subDirs = children.filter { it.isDirectory && !shouldSkipDirectory(it.name.orEmpty()) }

            val folderDisplayName = if (relativeFolderPath.isBlank()) {
                driveLabel
            } else {
                relativeFolderPath.substringAfterLast('/')
            }
            val fullFolderPath = if (relativeFolderPath.isBlank()) {
                driveLabel
            } else {
                "$driveLabel/$relativeFolderPath"
            }

            onProgress(
                ScanProgress(
                    isScanning = true,
                    scannedFiles = scannedFiles,
                    parsedVideos = parsedVideos,
                    currentFolder = fullFolderPath,
                ),
            )

            val imageCandidates = filesInDir.filter { file ->
                MediaFilenameParser.detectFileKind(file.name.orEmpty(), file.type) == MediaFileKind.IMAGE
            }
            val subtitleCandidates = filesInDir.filter { file ->
                MediaFilenameParser.detectFileKind(file.name.orEmpty(), file.type) == MediaFileKind.SUBTITLE
            }

            for (file in filesInDir) {
                val fileName = file.name ?: continue
                if (fileName.startsWith(".") || fileName.startsWith("._")) continue

                scannedFiles++
                val fileKind = MediaFilenameParser.detectFileKind(fileName, file.type)
                val fileUri = file.uri
                val fileSize = runCatching { file.length() }.getOrDefault(0L)
                val lastModified = runCatching { file.lastModified() }.getOrDefault(0L)
                val mimeType = file.type.orEmpty()

                if (fileKind == MediaFileKind.VIDEO) {
                    parsedVideos++
                    val stem = fileName.substringBeforeLast('.')
                    val sidecarPoster = imageCandidates.firstOrNull { img ->
                        MediaFilenameParser.isPosterImageCandidate(img.name.orEmpty(), stem)
                    }?.uri?.toString()
                    val sidecarSubtitle = subtitleCandidates.firstOrNull { sub ->
                        MediaFilenameParser.isSidecarSubtitleMatch(sub.name.orEmpty(), stem)
                    }?.uri?.toString()

                    val probed = probeVideoUri(
                        uri = fileUri,
                        extractFrame = sidecarPoster == null,
                    )
                    val parsed = MediaFilenameParser.parseVideoMetadata(
                        fileName = fileName,
                        folderPath = fullFolderPath,
                        videoWidth = probed.width,
                        videoHeight = probed.height,
                        durationMs = probed.durationMs,
                    )

                    results += UsbMediaFile(
                        uriString = fileUri.toString(),
                        rootUriString = rootUri.toString(),
                        driveLabel = driveLabel,
                        originalFileName = fileName,
                        displayTitle = parsed.cleanTitle,
                        folderPath = fullFolderPath,
                        folderName = folderDisplayName,
                        fileKind = MediaFileKind.VIDEO,
                        movieCategory = parsed.movieCategory,
                        mimeType = mimeType.ifBlank { "video/*" },
                        fileSizeBytes = fileSize,
                        lastModified = lastModified,
                        durationMs = probed.durationMs,
                        videoWidth = probed.width,
                        videoHeight = probed.height,
                        releaseYear = parsed.releaseYear,
                        resolutionBadge = parsed.resolutionBadge,
                        codecBadge = parsed.codecBadge,
                        seasonEpisodeTag = parsed.seasonEpisodeTag,
                        posterPath = sidecarPoster ?: probed.thumbnailPath,
                        sidecarSubtitleUri = sidecarSubtitle,
                    )

                    onProgress(
                        ScanProgress(
                            isScanning = true,
                            scannedFiles = scannedFiles,
                            parsedVideos = parsedVideos,
                            currentFolder = fullFolderPath,
                        ),
                    )
                } else {
                    results += UsbMediaFile(
                        uriString = fileUri.toString(),
                        rootUriString = rootUri.toString(),
                        driveLabel = driveLabel,
                        originalFileName = fileName,
                        displayTitle = fileName.substringBeforeLast('.').ifBlank { fileName },
                        folderPath = fullFolderPath,
                        folderName = folderDisplayName,
                        fileKind = fileKind,
                        movieCategory = MovieCategory.ALL,
                        mimeType = mimeType,
                        fileSizeBytes = fileSize,
                        lastModified = lastModified,
                        posterPath = if (fileKind == MediaFileKind.IMAGE) fileUri.toString() else null,
                    )
                }
            }

            for (subDir in subDirs) {
                val subName = subDir.name ?: continue
                val nextPath = if (relativeFolderPath.isBlank()) subName else "$relativeFolderPath/$subName"
                walkDirectory(subDir, nextPath, depth + 1)
            }
        }

        walkDirectory(rootDoc, "", 0)
        Pair(driveLabel, results)
    }

    /**
     * Unified MediaStore-based USB scanner for Android TV ROMs (including multi-partition drives like EFI + KINGSTON).
     * Queries all non-primary external volumes (plus EXTERNAL_CONTENT_URI) in MediaStore.Video, and if empty,
     * falls back to MediaStore.Files filtered by video file extensions (catches .mkv/.ts/.rmvb unindexed as video).
     */
    @Suppress("DEPRECATION")
    suspend fun scanAllExternalMediaStoreVideos(
        drives: List<UsbDriveInfo>,
        rootKey: String,
        onProgress: (ScanProgress) -> Unit,
    ): List<UsbMediaFile> = withContext(Dispatchers.IO) {
        val videoUris = mutableListOf<Uri>()
        val fileUris = mutableListOf<Uri>()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val names = runCatching { MediaStore.getExternalVolumeNames(context) }.getOrDefault(emptySet())
            val nonPrimary = names.filter {
                !it.equals(MediaStore.VOLUME_EXTERNAL_PRIMARY, ignoreCase = true) &&
                    !it.equals(MediaStore.VOLUME_EXTERNAL, ignoreCase = true)
            }
            nonPrimary.forEach { vol ->
                videoUris += MediaStore.Video.Media.getContentUri(vol)
                fileUris += MediaStore.Files.getContentUri(vol)
            }
        }
        if (MediaStore.Video.Media.EXTERNAL_CONTENT_URI !in videoUris) {
            videoUris += MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        }
        val externalFilesUri = MediaStore.Files.getContentUri("external")
        if (externalFilesUri !in fileUris) {
            fileUris += externalFilesUri
        }

        val results = mutableListOf<UsbMediaFile>()
        val seenUris = mutableSetOf<String>()
        val seenPaths = mutableSetOf<String>()
        val dirListingCache = mutableMapOf<String, List<File>>()
        val volumePrefixRegex = Regex("^/(?:storage|mnt/(?:media_rw|usb|usbhost|udisk|usb_storage|usb_disk|external_sd))/[^/]+/")

        fun isInternalStoragePath(path: String): Boolean {
            if (path.isBlank()) return false
            val lower = path.lowercase(Locale.ROOT)
            return lower.startsWith("/storage/emulated/") ||
                lower.startsWith("/sdcard/") ||
                lower.startsWith("/data/")
        }

        fun resolveDriveLabel(dataPath: String): String {
            if (dataPath.isNotBlank()) {
                val matched = drives.firstOrNull { d ->
                    (!d.directoryPath.isNullOrBlank() && dataPath.startsWith(d.directoryPath)) ||
                        (!d.uuid.isNullOrBlank() && dataPath.contains("/${d.uuid}/", ignoreCase = true))
                }
                if (matched != null) return matched.label
                val afterStorage = dataPath.removePrefix("/storage/").removePrefix("/mnt/media_rw/")
                val volFolder = afterStorage.substringBefore('/')
                if (volFolder.isNotBlank() && !volFolder.equals("emulated", ignoreCase = true)) {
                    return volFolder
                }
            }
            return drives.firstOrNull { it.isMounted }?.label ?: "外接 U 盘"
        }

        fun queryMediaStoreUri(baseUri: Uri, isFilesFallback: Boolean) {
            val projection = if (isFilesFallback) {
                arrayOf(
                    MediaStore.MediaColumns._ID,
                    MediaStore.MediaColumns.DISPLAY_NAME,
                    MediaStore.MediaColumns.SIZE,
                    MediaStore.MediaColumns.DATE_MODIFIED,
                    MediaStore.MediaColumns.MIME_TYPE,
                    MediaStore.MediaColumns.DATA,
                )
            } else {
                arrayOf(
                    MediaStore.MediaColumns._ID,
                    MediaStore.MediaColumns.DISPLAY_NAME,
                    MediaStore.MediaColumns.SIZE,
                    MediaStore.MediaColumns.DATE_MODIFIED,
                    MediaStore.Video.VideoColumns.DURATION,
                    MediaStore.Video.VideoColumns.WIDTH,
                    MediaStore.Video.VideoColumns.HEIGHT,
                    MediaStore.MediaColumns.MIME_TYPE,
                    MediaStore.MediaColumns.DATA,
                )
            }
            val cursor = runCatching {
                context.contentResolver.query(
                    baseUri,
                    projection,
                    null,
                    null,
                    "${MediaStore.MediaColumns.DISPLAY_NAME} ASC",
                )
            }.onFailure { err ->
                UsbDiagnosticLogger.log("SCAN_MS", "query $baseUri error: ${err.javaClass.simpleName}: ${err.message}")
            }.getOrNull() ?: return

            UsbDiagnosticLogger.log("SCAN_MS", "uri=$baseUri filesFallback=$isFilesFallback rows=${cursor.count}")

            cursor.use { c ->
                val idIdx = c.getColumnIndex(MediaStore.MediaColumns._ID)
                val nameIdx = c.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                val sizeIdx = c.getColumnIndex(MediaStore.MediaColumns.SIZE)
                val modIdx = c.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED)
                val durIdx = c.getColumnIndex(MediaStore.Video.VideoColumns.DURATION)
                val wIdx = c.getColumnIndex(MediaStore.Video.VideoColumns.WIDTH)
                val hIdx = c.getColumnIndex(MediaStore.Video.VideoColumns.HEIGHT)
                val mimeIdx = c.getColumnIndex(MediaStore.MediaColumns.MIME_TYPE)
                val dataIdx = c.getColumnIndex(MediaStore.MediaColumns.DATA)

                if (idIdx < 0) return

                while (c.moveToNext()) {
                    val dataPath = if (dataIdx >= 0) c.getString(dataIdx).orEmpty() else ""
                    if (isInternalStoragePath(dataPath)) continue

                    val rawName = if (nameIdx >= 0) c.getString(nameIdx).orEmpty() else ""
                    val fileName = rawName.ifBlank { dataPath.substringAfterLast('/') }
                    if (fileName.isBlank() || fileName.startsWith(".") || fileName.startsWith("._")) continue

                    val mimeType = if (mimeIdx >= 0) c.getString(mimeIdx).orEmpty() else ""
                    if (isFilesFallback && MediaFilenameParser.detectFileKind(fileName, mimeType) != MediaFileKind.VIDEO) {
                        continue
                    }

                    val contentUri = ContentUris.withAppendedId(baseUri, c.getLong(idIdx))
                    val uriStr = contentUri.toString()
                    if (!seenUris.add(uriStr)) continue
                    if (dataPath.isNotBlank() && !seenPaths.add(dataPath)) continue

                    val driveLabel = resolveDriveLabel(dataPath)
                    val relativeDir = if (dataPath.isNotBlank()) {
                        dataPath.replaceFirst(volumePrefixRegex, "").substringBeforeLast('/', "")
                    } else {
                        ""
                    }
                    if (relativeDir.split('/').any { it.isNotBlank() && shouldSkipDirectory(it) }) continue

                    val fullFolderPath = if (relativeDir.isBlank()) driveLabel else "$driveLabel/$relativeDir"
                    val folderDisplayName = if (relativeDir.isBlank()) driveLabel else relativeDir.substringAfterLast('/')
                    val stem = fileName.substringBeforeLast('.')

                    var sidecarPoster: String? = null
                    var sidecarSubtitle: String? = null
                    val parentDir = dataPath.takeIf { it.isNotBlank() }?.let { File(it).parentFile }
                    if (parentDir != null) {
                        val siblings = dirListingCache.getOrPut(parentDir.absolutePath) {
                            runCatching { parentDir.listFiles()?.toList() }.getOrNull().orEmpty()
                        }
                        sidecarPoster = siblings.firstOrNull {
                            MediaFilenameParser.detectFileKind(it.name, guessMimeType(it.name)) == MediaFileKind.IMAGE &&
                                MediaFilenameParser.isPosterImageCandidate(it.name, stem)
                        }?.absolutePath
                        sidecarSubtitle = siblings.firstOrNull {
                            MediaFilenameParser.detectFileKind(it.name, guessMimeType(it.name)) == MediaFileKind.SUBTITLE &&
                                MediaFilenameParser.isSidecarSubtitleMatch(it.name, stem)
                        }?.let { Uri.fromFile(it).toString() }
                    }

                    val probed = probeVideoUri(uri = contentUri, extractFrame = sidecarPoster == null)
                    val durationMs = (if (durIdx >= 0) c.getLong(durIdx) else 0L).takeIf { it > 0L } ?: probed.durationMs
                    val width = (if (wIdx >= 0) c.getInt(wIdx) else 0).takeIf { it > 0 } ?: probed.width
                    val height = (if (hIdx >= 0) c.getInt(hIdx) else 0).takeIf { it > 0 } ?: probed.height
                    val fileSize = if (sizeIdx >= 0) c.getLong(sizeIdx) else 0L
                    val lastMod = if (modIdx >= 0) c.getLong(modIdx) * 1000L else 0L

                    val parsed = MediaFilenameParser.parseVideoMetadata(
                        fileName = fileName,
                        folderPath = fullFolderPath,
                        videoWidth = width,
                        videoHeight = height,
                        durationMs = durationMs,
                    )

                    results += UsbMediaFile(
                        uriString = uriStr,
                        rootUriString = rootKey,
                        driveLabel = driveLabel,
                        originalFileName = fileName,
                        displayTitle = parsed.cleanTitle,
                        folderPath = fullFolderPath,
                        folderName = folderDisplayName,
                        fileKind = MediaFileKind.VIDEO,
                        movieCategory = parsed.movieCategory,
                        mimeType = mimeType.ifBlank { "video/*" },
                        fileSizeBytes = fileSize,
                        lastModified = lastMod,
                        durationMs = durationMs,
                        videoWidth = width,
                        videoHeight = height,
                        releaseYear = parsed.releaseYear,
                        resolutionBadge = parsed.resolutionBadge,
                        codecBadge = parsed.codecBadge,
                        seasonEpisodeTag = parsed.seasonEpisodeTag,
                        posterPath = sidecarPoster ?: probed.thumbnailPath,
                        sidecarSubtitleUri = sidecarSubtitle,
                    )
                    onProgress(
                        ScanProgress(
                            isScanning = true,
                            scannedFiles = results.size,
                            parsedVideos = results.size,
                            currentFolder = fullFolderPath,
                        ),
                    )
                }
            }
        }

        for (uri in videoUris) {
            queryMediaStoreUri(uri, isFilesFallback = false)
        }
        if (results.isEmpty()) {
            for (uri in fileUris) {
                queryMediaStoreUri(uri, isFilesFallback = true)
            }
        }
        results
    }

    suspend fun parseSingleDocumentUri(uri: Uri): UsbMediaFile = withContext(Dispatchers.IO) {
        var displayName = uri.lastPathSegment?.substringAfterLast('/') ?: "本地视频"
        var fileSize = 0L
        runCatching {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0) {
                        cursor.getString(nameIdx)?.takeIf { it.isNotBlank() }?.let { displayName = it }
                    }
                    if (sizeIdx >= 0) {
                        fileSize = cursor.getLong(sizeIdx)
                    }
                }
            }
        }
        val mimeType = runCatching { context.contentResolver.getType(uri) }.getOrNull().orEmpty()
        val probed = probeVideoUri(uri = uri, extractFrame = true)
        val parsed = MediaFilenameParser.parseVideoMetadata(
            fileName = displayName,
            folderPath = "快速播放",
            videoWidth = probed.width,
            videoHeight = probed.height,
            durationMs = probed.durationMs,
        )
        UsbMediaFile(
            uriString = uri.toString(),
            rootUriString = SINGLE_VIDEO_ROOT_KEY,
            driveLabel = "外接文件",
            originalFileName = displayName,
            displayTitle = parsed.cleanTitle,
            folderPath = "快速打开影片",
            folderName = "快速打开影片",
            fileKind = MediaFileKind.VIDEO,
            movieCategory = parsed.movieCategory,
            mimeType = mimeType.ifBlank { "video/*" },
            fileSizeBytes = fileSize,
            lastModified = System.currentTimeMillis(),
            durationMs = probed.durationMs,
            videoWidth = probed.width,
            videoHeight = probed.height,
            releaseYear = parsed.releaseYear,
            resolutionBadge = parsed.resolutionBadge,
            codecBadge = parsed.codecBadge,
            seasonEpisodeTag = parsed.seasonEpisodeTag,
            posterPath = probed.thumbnailPath,
        )
    }

    fun clearPosterCache() {
        runCatching {
            posterCacheDir.listFiles()?.forEach { it.delete() }
        }
    }

    private fun shouldSkipDirectory(name: String): Boolean {
        if (name.isBlank() || name.startsWith(".")) return true
        val lower = name.lowercase(Locale.ROOT)
        return lower == "android" ||
            lower == "lost.dir" ||
            lower == "system volume information" ||
            lower == "\$recycle.bin" ||
            lower == "found.000"
    }

    private fun guessMimeType(fileName: String): String {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext).orEmpty()
    }

    private data class VideoProbeResult(
        val durationMs: Long = 0L,
        val width: Int = 0,
        val height: Int = 0,
        val thumbnailPath: String? = null,
    )

    private fun probeVideoFile(file: File, extractFrame: Boolean): VideoProbeResult {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            extractMetadataAndThumbnail(
                retriever = retriever,
                uniqueKey = file.absolutePath,
                extractFrame = extractFrame,
                localFile = file,
            )
        } catch (_: Throwable) {
            val fallbackThumb = if (extractFrame) extractThumbnailUtilsFallback(file) else null
            VideoProbeResult(thumbnailPath = fallbackThumb)
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun probeVideoUri(uri: Uri, extractFrame: Boolean): VideoProbeResult {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            extractMetadataAndThumbnail(
                retriever = retriever,
                uniqueKey = uri.toString(),
                extractFrame = extractFrame,
                localFile = null,
            )
        } catch (_: Throwable) {
            VideoProbeResult()
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun extractMetadataAndThumbnail(
        retriever: MediaMetadataRetriever,
        uniqueKey: String,
        extractFrame: Boolean,
        localFile: File?,
    ): VideoProbeResult {
        val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
            ?.toLongOrNull() ?: 0L
        val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
            ?.toIntOrNull() ?: 0
        val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
            ?.toIntOrNull() ?: 0

        var savedThumbPath: String? = null
        if (extractFrame) {
            val targetFile = File(posterCacheDir, "${hashUri(uniqueKey)}.jpg")
            if (targetFile.exists() && targetFile.length() > 0L) {
                savedThumbPath = targetFile.absolutePath
            } else {
                // Tier 2: Read embedded cover artwork inside MP4/M4V/MOV/MKV container metadata (covr atom)
                val embeddedBytes = runCatching { retriever.embeddedPicture }.getOrNull()
                val embeddedBitmap = embeddedBytes?.let { bytes ->
                    runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()
                }
                if (embeddedBitmap != null) {
                    savedThumbPath = saveScaledThumbnail(embeddedBitmap, targetFile)
                    embeddedBitmap.recycle()
                }

                // Tier 3: Extract a representative video keyframe (skipping dark opening credits)
                if (savedThumbPath == null) {
                    val sampleTimeUs = when {
                        durationMs > 180_000L -> (durationMs * 150L).coerceAtMost(90_000_000L)
                        durationMs > 15_000L -> durationMs * 250L
                        else -> 1_000_000L
                    }
                    val frameBitmap =
                        (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                            runCatching {
                                retriever.getScaledFrameAtTime(
                                    sampleTimeUs,
                                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                                    640,
                                    640,
                                )
                            }.getOrNull()
                        } else {
                            null
                        })
                            ?: runCatching {
                                retriever.getFrameAtTime(sampleTimeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                            }.getOrNull()
                            ?: runCatching {
                                retriever.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_NEXT_SYNC)
                            }.getOrNull()
                            ?: runCatching {
                                retriever.getFrameAtTime(-1L)
                            }.getOrNull()
                    if (frameBitmap != null) {
                        savedThumbPath = saveScaledThumbnail(frameBitmap, targetFile)
                        frameBitmap.recycle()
                    }
                }

                // Tier 4: Android ThumbnailUtils fallback for local USB files
                if (savedThumbPath == null && localFile != null) {
                    savedThumbPath = extractThumbnailUtilsFallback(localFile)
                }
            }
        }
        return VideoProbeResult(
            durationMs = durationMs,
            width = width,
            height = height,
            thumbnailPath = savedThumbPath,
        )
    }

    @Suppress("DEPRECATION")
    private fun extractThumbnailUtilsFallback(file: File): String? {
        val targetFile = File(posterCacheDir, "${hashUri(file.absolutePath)}.jpg")
        val bmp = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ThumbnailUtils.createVideoThumbnail(file, Size(480, 640), null)
            } else {
                ThumbnailUtils.createVideoThumbnail(file.absolutePath, MediaStore.Video.Thumbnails.MINI_KIND)
            }
        }.getOrNull() ?: return null
        val path = saveScaledThumbnail(bmp, targetFile)
        bmp.recycle()
        return path
    }

    private fun saveScaledThumbnail(source: Bitmap, destination: File): String? {
        val tempFile = File(destination.parentFile, "${destination.name}.tmp")
        return runCatching {
            val maxDim = 640
            val scale = minOf(1f, maxDim.toFloat() / maxOf(source.width, source.height).coerceAtLeast(1))
            val targetW = (source.width * scale).toInt().coerceAtLeast(1)
            val targetH = (source.height * scale).toInt().coerceAtLeast(1)
            val scaled = if (scale < 1f) {
                Bitmap.createScaledBitmap(source, targetW, targetH, true)
            } else {
                source
            }
            FileOutputStream(tempFile).use { out ->
                scaled.compress(Bitmap.CompressFormat.JPEG, 82, out)
            }
            if (scaled !== source) {
                scaled.recycle()
            }
            if (destination.exists()) destination.delete()
            if (!tempFile.renameTo(destination)) {
                tempFile.copyTo(destination, overwrite = true)
                tempFile.delete()
            }
            destination.absolutePath
        }.onFailure {
            runCatching { tempFile.delete() }
        }.getOrNull()
    }

    private fun hashUri(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray())
        return bytes.take(12).joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val MAX_SCAN_DEPTH = 7
        const val SINGLE_VIDEO_ROOT_KEY = "single_document_root"
        const val DIRECT_USB_ROOT_PREFIX = "direct_usb://"
    }
}
