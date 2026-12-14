package com.example.data.usb

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.media.MediaDataSource
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import android.webkit.MimeTypeMap
import com.example.data.model.MediaFileKind
import com.example.data.model.ScanProgress
import com.example.data.model.UsbDriveInfo
import com.example.data.model.UsbMediaFile
import com.example.data.usb.fs.ExFatFileSystemCreator
import com.example.data.usb.fs.NtfsFileSystemCreator
import com.example.data.usb.fs.UsbBlockReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.jahnen.libaums.core.UsbMassStorageDevice
import me.jahnen.libaums.core.fs.FileSystem
import me.jahnen.libaums.core.fs.FileSystemFactory
import me.jahnen.libaums.core.fs.UsbFile
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

object UsbRawHostManager {
    const val USB_RAW_URI_SCHEME = "usbraw"
    const val ACTION_USB_RAW_PERMISSION = "com.example.action.USB_RAW_PERMISSION"
    private const val MAX_SCAN_DEPTH = 7
    private const val MAX_POSTER_BYTES = 5 * 1024 * 1024L

    data class ActivePartition(
        val device: UsbMassStorageDevice,
        val deviceKey: String,
        val stableKey: String,
        val partitionIndex: Int,
        val volumeLabel: String,
        val fileSystem: FileSystem,
        val fileIndex: ConcurrentHashMap<String, UsbFile> = ConcurrentHashMap(),
        val lock: Any = Any(),
    )

    data class ProbedUsbVideo(
        val durationMs: Long,
        val width: Int,
        val height: Int,
        val resolutionBadge: String,
        val posterPath: String?,
    )

    private val fsRegistered = AtomicBoolean(false)
    private val activePartitions = ConcurrentHashMap<String, ActivePartition>()
    private val unsupportedDeviceKeys = ConcurrentHashMap.newKeySet<String>()
    private val openDevices = mutableListOf<UsbMassStorageDevice>()
    private var openDeviceKeySet: Set<String> = emptySet()
    private val activeStreamCount = AtomicInteger(0)

    @Volatile
    var isSafPickerActive: Boolean = false

    @Volatile
    var isPlayerActive: Boolean = false

    @Volatile
    var lastUsbActionElapsedMs: Long = 0L

    fun ensureFileSystemsRegistered() {
        if (fsRegistered.compareAndSet(false, true)) {
            FileSystemFactory.registerFileSystem(ExFatFileSystemCreator(), 2)
            FileSystemFactory.registerFileSystem(NtfsFileSystemCreator(), 3)
        }
    }

    private fun deviceKey(device: UsbDevice): String =
        "${device.vendorId}:${device.productId}:${device.deviceId}"

    fun onStreamOpened() {
        activeStreamCount.incrementAndGet()
    }

    fun onStreamClosed() {
        while (true) {
            val cur = activeStreamCount.get()
            if (cur <= 0) break
            if (activeStreamCount.compareAndSet(cur, cur - 1)) break
        }
    }

    fun isStreamingActive(): Boolean = activeStreamCount.get() > 0

    fun isPlaybackBusy(): Boolean = isPlayerActive || isStreamingActive()

    fun hasActivePartitions(): Boolean = activePartitions.isNotEmpty()

    fun getActiveDriveInfos(): List<UsbDriveInfo> {
        return activePartitions.entries.map { (key, ap) ->
            UsbDriveInfo(
                id = "usbraw_$key",
                label = ap.volumeLabel,
                uuid = key,
                state = Environment.MEDIA_MOUNTED,
                isMounted = true,
                isRemovable = true,
                directoryPath = null,
                canDirectRead = false,
            )
        }
    }

    fun shouldSuppressSystemVolumeUnmount(context: Context): Boolean {
        if (isSafPickerActive || activePartitions.isNotEmpty()) return true
        val elapsed = SystemClock.elapsedRealtime() - lastUsbActionElapsedMs
        return elapsed in 0L..8_000L && discoverMassStorageDevices(context).isNotEmpty()
    }

    fun discoverMassStorageDevices(context: Context): List<UsbMassStorageDevice> {
        ensureFileSystemsRegistered()
        return runCatching { UsbMassStorageDevice.getMassStorageDevices(context).toList() }
            .onFailure { UsbDiagnosticLogger.log("USB_RAW", "discover error: ${it.message}") }
            .getOrDefault(emptyList())
    }

    fun hasAnyPermittedDevice(context: Context): Boolean {
        val usbManager = context.getSystemService(Context.USB_SERVICE) as? UsbManager ?: return false
        val devices = discoverMassStorageDevices(context)
        return devices.any { usbManager.hasPermission(it.usbDevice) }
    }

    fun hasUsablePermittedDevice(context: Context): Boolean {
        val usbManager = context.getSystemService(Context.USB_SERVICE) as? UsbManager ?: return false
        val devices = discoverMassStorageDevices(context)
        return devices.any {
            usbManager.hasPermission(it.usbDevice) && deviceKey(it.usbDevice) !in unsupportedDeviceKeys
        }
    }

    fun hasUnpermittedUsbRawCandidate(context: Context): Boolean {
        val usbManager = context.getSystemService(Context.USB_SERVICE) as? UsbManager ?: return false
        val devices = discoverMassStorageDevices(context)
        return devices.any {
            !usbManager.hasPermission(it.usbDevice) && deviceKey(it.usbDevice) !in unsupportedDeviceKeys
        }
    }

    fun firstUnpermittedDeviceKey(context: Context): String? {
        val usbManager = context.getSystemService(Context.USB_SERVICE) as? UsbManager ?: return null
        val devices = discoverMassStorageDevices(context)
        return devices.firstOrNull {
            !usbManager.hasPermission(it.usbDevice) && deviceKey(it.usbDevice) !in unsupportedDeviceKeys
        }?.let { deviceKey(it.usbDevice) }
    }

    fun requestPermissionForNextDevice(context: Context): Boolean {
        val usbManager = context.getSystemService(Context.USB_SERVICE) as? UsbManager ?: return false
        val devices = discoverMassStorageDevices(context)
        UsbDiagnosticLogger.log("USB_RAW", "requestPermission devices=${devices.size}")
        val target = devices.firstOrNull {
            !usbManager.hasPermission(it.usbDevice) && deviceKey(it.usbDevice) !in unsupportedDeviceKeys
        } ?: devices.firstOrNull { !usbManager.hasPermission(it.usbDevice) } ?: return false

        val intent = Intent(ACTION_USB_RAW_PERMISSION).setPackage(context.packageName)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
        val pendingIntent = PendingIntent.getBroadcast(context, 0, intent, flags)
        usbManager.requestPermission(target.usbDevice, pendingIntent)
        return true
    }

    fun onUsbHardwareDetached(context: Context) {
        val remainingKeys = discoverMassStorageDevices(context).map { deviceKey(it.usbDevice) }.toSet()
        if (remainingKeys.isEmpty()) {
            closeAll()
            unsupportedDeviceKeys.clear()
            return
        }
        unsupportedDeviceKeys.retainAll(remainingKeys)
        val stalePartKeys = activePartitions.entries
            .filter { it.value.deviceKey !in remainingKeys }
            .map { it.key }
        stalePartKeys.forEach { activePartitions.remove(it) }
        synchronized(openDevices) {
            val iter = openDevices.iterator()
            while (iter.hasNext()) {
                val dev = iter.next()
                if (deviceKey(dev.usbDevice) !in remainingKeys) {
                    runCatching { dev.close() }
                    iter.remove()
                }
            }
            openDeviceKeySet = openDevices.map { deviceKey(it.usbDevice) }.toSet()
        }
    }

    suspend fun scanPermittedDevices(
        context: Context,
        rootKey: String,
        onProgress: (ScanProgress) -> Unit,
    ): List<UsbMediaFile> = withContext(Dispatchers.IO) {
        ensureFileSystemsRegistered()
        if (isSafPickerActive) {
            UsbDiagnosticLogger.log("USB_RAW", "skip scan while SAF picker active")
            return@withContext emptyList()
        }
        val usbManager = context.getSystemService(Context.USB_SERVICE) as? UsbManager
            ?: return@withContext emptyList()
        val devices = discoverMassStorageDevices(context)
        val permitted = devices.filter { usbManager.hasPermission(it.usbDevice) }
        val usablePermitted = permitted.filter { deviceKey(it.usbDevice) !in unsupportedDeviceKeys }
        UsbDiagnosticLogger.log(
            "USB_RAW",
            "scan total=${devices.size} permitted=${permitted.size} usable=${usablePermitted.size}",
        )
        if (usablePermitted.isEmpty()) return@withContext emptyList()

        val targetKeySet = usablePermitted.map { deviceKey(it.usbDevice) }.toSet()
        val posterCacheDir = File(context.cacheDir, "usb_posters").apply { mkdirs() }
        val results = mutableListOf<UsbMediaFile>()
        var scannedFiles = 0

        val canReuseOpen = activePartitions.isNotEmpty() && openDeviceKeySet == targetKeySet
        if (canReuseOpen) {
            UsbDiagnosticLogger.log("USB_RAW", "reusing ${activePartitions.size} open partition(s)")
            for (active in activePartitions.values.sortedBy { it.partitionIndex }) {
                scannedFiles += walkActivePartition(
                    active = active,
                    rootKey = rootKey,
                    posterCacheDir = posterCacheDir,
                    results = results,
                    initialScannedFiles = scannedFiles,
                    onProgress = onProgress,
                )
            }
            UsbDiagnosticLogger.log("USB_RAW", "scan complete (reused) files=$scannedFiles videos=${results.size}")
            return@withContext results
        }

        closeAll()
        lastUsbActionElapsedMs = SystemClock.elapsedRealtime()
        val initializedKeys = mutableSetOf<String>()

        for (dev in usablePermitted) {
            val dKey = deviceKey(dev.usbDevice)
            runCatching {
                dev.init()
                lastUsbActionElapsedMs = SystemClock.elapsedRealtime()
                val deviceId = dev.usbDevice.deviceId
                val partitions = dev.partitions
                if (partitions.isEmpty()) {
                    UsbDiagnosticLogger.log("USB_RAW", "dev=$deviceId partitions=0 (unsupported fs), closed & remembered")
                    unsupportedDeviceKeys += dKey
                    runCatching { dev.close() }
                    return@runCatching
                }
                UsbDiagnosticLogger.log("USB_RAW", "dev=$deviceId partitions=${partitions.size}")

                var dataPartitionsCount = 0
                partitions.forEachIndexed { partIdx, partition ->
                    val fs = partition.fileSystem
                    val rawLabel = fs.volumeLabel.trim()
                    val isEfiPart = partitions.size > 1 && (
                        rawLabel.equals("EFI", ignoreCase = true) ||
                            rawLabel.equals("ESP", ignoreCase = true) ||
                            (
                                fs.capacity in 1L..(512L * 1024L * 1024L) &&
                                    runCatching { fs.rootDirectory.search("EFI")?.isDirectory == true }.getOrDefault(false)
                                )
                        )
                    if (isEfiPart) {
                        UsbDiagnosticLogger.log("USB_RAW", "skip EFI partition idx=$partIdx label=$rawLabel")
                        return@forEachIndexed
                    }
                    dataPartitionsCount++
                    val label = rawLabel.ifBlank { "USB_${deviceId}_P${partIdx + 1}" }
                    val stableKey = String.format(
                        Locale.US,
                        "%04x_%04x_p%d",
                        dev.usbDevice.vendorId,
                        dev.usbDevice.productId,
                        partIdx,
                    )
                    val active = ActivePartition(
                        device = dev,
                        deviceKey = dKey,
                        stableKey = stableKey,
                        partitionIndex = partIdx,
                        volumeLabel = label,
                        fileSystem = fs,
                    )
                    activePartitions[stableKey] = active
                    scannedFiles += walkActivePartition(
                        active = active,
                        rootKey = rootKey,
                        posterCacheDir = posterCacheDir,
                        results = results,
                        initialScannedFiles = scannedFiles,
                        onProgress = onProgress,
                    )
                }

                if (dataPartitionsCount == 0) {
                    UsbDiagnosticLogger.log("USB_RAW", "dev=$deviceId only EFI partitions found, closed")
                    unsupportedDeviceKeys += dKey
                    runCatching { dev.close() }
                } else {
                    synchronized(openDevices) { openDevices += dev }
                    initializedKeys += dKey
                }
            }.onFailure { err ->
                UsbDiagnosticLogger.log("USB_RAW", "init/scan error: ${err.javaClass.simpleName}: ${err.message}")
                runCatching { dev.close() }
            }
        }
        synchronized(openDevices) {
            openDeviceKeySet = initializedKeys.toSet()
        }
        UsbDiagnosticLogger.log("USB_RAW", "scan complete files=$scannedFiles videos=${results.size}")
        results
    }

    private fun walkActivePartition(
        active: ActivePartition,
        rootKey: String,
        posterCacheDir: File,
        results: MutableList<UsbMediaFile>,
        initialScannedFiles: Int,
        onProgress: (ScanProgress) -> Unit,
    ): Int {
        var scannedCount = 0
        val label = active.volumeLabel
        val stableKey = active.stableKey

        fun walk(dir: UsbFile, relativePath: String, depth: Int) {
            if (depth > MAX_SCAN_DEPTH) return
            val children = synchronized(active.lock) {
                runCatching { dir.listFiles() }.getOrNull()
            } ?: return

            val filesInDir = children.filter { !it.isDirectory }
            val subDirs = children.filter { it.isDirectory && !shouldSkipDirectory(it.name) }

            val fullFolderPath = if (relativePath.isBlank()) label else "$label/$relativePath"
            val folderDisplayName = if (relativePath.isBlank()) label else relativePath.substringAfterLast('/')

            onProgress(
                ScanProgress(
                    isScanning = true,
                    scannedFiles = initialScannedFiles + scannedCount,
                    parsedVideos = results.size,
                    currentFolder = fullFolderPath,
                ),
            )

            val imageCandidates = filesInDir.filter { f ->
                MediaFilenameParser.detectFileKind(f.name, guessMime(f.name)) == MediaFileKind.IMAGE
            }
            val subtitleCandidates = filesInDir.filter { f ->
                MediaFilenameParser.detectFileKind(f.name, guessMime(f.name)) == MediaFileKind.SUBTITLE
            }

            for (file in filesInDir) {
                val fileName = file.name
                if (fileName.startsWith(".") || fileName.startsWith("._")) continue
                val fileRelPath = if (relativePath.isBlank()) fileName else "$relativePath/$fileName"
                active.fileIndex[fileRelPath] = file
                scannedCount++

                val mimeType = guessMime(fileName)
                val kind = MediaFilenameParser.detectFileKind(fileName, mimeType)
                if (kind != MediaFileKind.VIDEO) continue

                val stem = fileName.substringBeforeLast('.')
                val encodedRel = Uri.encode(fileRelPath, "/")
                val rawUri = "$USB_RAW_URI_SCHEME://$stableKey/$encodedRel"

                val sidecarImg = imageCandidates.firstOrNull { img ->
                    MediaFilenameParser.isPosterImageCandidate(img.name, stem)
                }
                val cachedSidecarPoster = sidecarImg?.let { imgFile ->
                    cachePosterImage(imgFile, active.lock, posterCacheDir, "$stableKey/$fileRelPath")
                }
                val cachedThumbFile = File(posterCacheDir, "${hashKey("thumb_$rawUri")}.jpg")
                val existingThumb = if (cachedThumbFile.exists() && cachedThumbFile.length() > 0L) {
                    cachedThumbFile.absolutePath
                } else {
                    null
                }

                val sidecarSubUri = subtitleCandidates.firstOrNull { sub ->
                    MediaFilenameParser.isSidecarSubtitleMatch(sub.name, stem)
                }?.let { subFile ->
                    val subRelPath = if (relativePath.isBlank()) subFile.name else "$relativePath/${subFile.name}"
                    "$USB_RAW_URI_SCHEME://$stableKey/${Uri.encode(subRelPath, "/")}"
                }

                val parsed = MediaFilenameParser.parseVideoMetadata(
                    fileName = fileName,
                    folderPath = fullFolderPath,
                    videoWidth = 0,
                    videoHeight = 0,
                    durationMs = 0L,
                )

                results += UsbMediaFile(
                    uriString = rawUri,
                    rootUriString = rootKey,
                    driveLabel = label,
                    originalFileName = fileName,
                    displayTitle = parsed.cleanTitle,
                    folderPath = fullFolderPath,
                    folderName = folderDisplayName,
                    fileKind = MediaFileKind.VIDEO,
                    movieCategory = parsed.movieCategory,
                    mimeType = mimeType.ifBlank { "video/*" },
                    fileSizeBytes = file.length,
                    lastModified = file.lastModified(),
                    durationMs = 0L,
                    videoWidth = 0,
                    videoHeight = 0,
                    releaseYear = parsed.releaseYear,
                    resolutionBadge = parsed.resolutionBadge,
                    codecBadge = parsed.codecBadge,
                    seasonEpisodeTag = parsed.seasonEpisodeTag,
                    posterPath = cachedSidecarPoster ?: existingThumb,
                    sidecarSubtitleUri = sidecarSubUri,
                )
                onProgress(
                    ScanProgress(
                        isScanning = true,
                        scannedFiles = initialScannedFiles + scannedCount,
                        parsedVideos = results.size,
                        currentFolder = fullFolderPath,
                    ),
                )
            }

            for (sub in subDirs) {
                val nextPath = if (relativePath.isBlank()) sub.name else "$relativePath/${sub.name}"
                walk(sub, nextPath, depth + 1)
            }
        }

        walk(active.fileSystem.rootDirectory, "", 0)
        return scannedCount
    }

    fun resolveUsbFile(uri: Uri): Pair<UsbFile, Any>? {
        if (uri.scheme != USB_RAW_URI_SCHEME) return null
        val stableKey = uri.host ?: return null
        val relPath = uri.path?.trimStart('/') ?: return null
        val active = activePartitions[stableKey] ?: return null
        val usbFile = active.fileIndex[relPath] ?: synchronized(active.lock) {
            runCatching { active.fileSystem.rootDirectory.search(relPath) }.getOrNull()
        } ?: return null
        return Pair(usbFile, active.lock)
    }

    fun probeUsbRawVideo(
        uriString: String,
        originalFileName: String,
        folderPath: String,
        posterCacheDir: File,
    ): ProbedUsbVideo? {
        if (isPlaybackBusy()) return null
        val resolved = resolveUsbFile(Uri.parse(uriString)) ?: return null
        val usbFile = resolved.first
        val fileLock = resolved.second
        if (usbFile.length <= 0L) return null

        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(UsbFileMediaDataSource(usbFile, fileLock))
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                ?.toIntOrNull() ?: 0
            val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                ?.toIntOrNull() ?: 0

            val thumbFile = File(posterCacheDir, "${hashKey("thumb_$uriString")}.jpg")
            var savedThumb: String? = if (isValidImageFile(thumbFile)) {
                thumbFile.absolutePath
            } else {
                null
            }

            if (savedThumb == null && !isPlaybackBusy()) {
                val embedded = runCatching { retriever.embeddedPicture }.getOrNull()
                val embeddedBmp = embedded?.let { bytes ->
                    runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()
                }
                if (embeddedBmp != null) {
                    savedThumb = saveScaledJpeg(embeddedBmp, thumbFile)
                    embeddedBmp.recycle()
                }
            }

            if (savedThumb == null && !isPlaybackBusy()) {
                val sampleTimeUs = when {
                    durationMs > 180_000L -> (durationMs * 150L).coerceAtMost(90_000_000L)
                    durationMs > 15_000L -> durationMs * 250L
                    else -> 1_000_000L
                }
                val frameBmp =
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
                if (frameBmp != null) {
                    savedThumb = saveScaledJpeg(frameBmp, thumbFile)
                    frameBmp.recycle()
                }
            }

            val parsed = MediaFilenameParser.parseVideoMetadata(
                fileName = originalFileName,
                folderPath = folderPath,
                videoWidth = width,
                videoHeight = height,
                durationMs = durationMs,
            )
            ProbedUsbVideo(
                durationMs = durationMs,
                width = width,
                height = height,
                resolutionBadge = parsed.resolutionBadge,
                posterPath = savedThumb,
            )
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    fun closeAll() {
        activePartitions.clear()
        synchronized(openDevices) {
            openDevices.forEach { dev ->
                runCatching { dev.close() }
            }
            openDevices.clear()
            openDeviceKeySet = emptySet()
        }
    }

    private class UsbFileMediaDataSource(
        private val usbFile: UsbFile,
        private val lock: Any,
    ) : MediaDataSource() {
        private val fileLength = usbFile.length
        private val cacheBuf = ByteArray(32 * 1024)
        private var cacheStart = -1L
        private var cacheLen = 0

        override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
            if (position < 0L || position >= fileLength) return -1
            if (size <= 0) return 0
            val want = minOf(size.toLong(), fileLength - position).toInt()
            if (want <= 0) return -1

            if (cacheStart >= 0L && position >= cacheStart && position < cacheStart + cacheLen) {
                val cacheOff = (position - cacheStart).toInt()
                val avail = minOf(want, cacheLen - cacheOff)
                System.arraycopy(cacheBuf, cacheOff, buffer, offset, avail)
                return avail
            }

            if (want <= cacheBuf.size) {
                val fillTarget = minOf(cacheBuf.size.toLong(), fileLength - position).toInt()
                var filled = 0
                while (filled < fillTarget) {
                    val chunk = minOf(UsbBlockReader.MAX_USB_CHUNK_BYTES, fillTarget - filled)
                    val bb = ByteBuffer.wrap(cacheBuf, filled, chunk)
                    synchronized(lock) {
                        usbFile.read(position + filled, bb)
                    }
                    val got = bb.position() - filled
                    if (got <= 0) break
                    filled += got
                }
                if (filled <= 0) return -1
                cacheStart = position
                cacheLen = filled
                val toCopy = minOf(want, filled)
                System.arraycopy(cacheBuf, 0, buffer, offset, toCopy)
                return toCopy
            }

            val toRead = minOf(want, UsbBlockReader.MAX_USB_CHUNK_BYTES)
            val bb = ByteBuffer.wrap(buffer, offset, toRead)
            synchronized(lock) {
                usbFile.read(position, bb)
            }
            val read = bb.position() - offset
            return if (read > 0) read else -1
        }

        override fun getSize(): Long = fileLength

        override fun close() = Unit
    }

    private fun isValidImageFile(file: File): Boolean {
        if (!file.exists() || file.length() <= 0L) return false
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, opts)
        return opts.outWidth > 0 && opts.outHeight > 0
    }

    private fun saveScaledJpeg(source: Bitmap, destination: File): String? {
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
            if (scaled !== source) scaled.recycle()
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

    private fun cachePosterImage(
        usbImage: UsbFile,
        lock: Any,
        cacheDir: File,
        uniqueKey: String,
    ): String? {
        if (usbImage.length <= 0L || usbImage.length > MAX_POSTER_BYTES) return null
        val target = File(cacheDir, "${hashKey(uniqueKey)}.img")
        if (target.exists() && target.length() > 0L) return target.absolutePath
        return runCatching {
            val buf = ByteBuffer.allocate(UsbBlockReader.MAX_USB_CHUNK_BYTES)
            var offset = 0L
            FileOutputStream(target).use { out ->
                while (offset < usbImage.length) {
                    buf.clear()
                    val toRead = minOf(buf.capacity().toLong(), usbImage.length - offset).toInt()
                    buf.limit(toRead)
                    synchronized(lock) { usbImage.read(offset, buf) }
                    out.write(buf.array(), 0, toRead)
                    offset += toRead
                }
            }
            target.absolutePath
        }.getOrNull()
    }

    private fun shouldSkipDirectory(name: String): Boolean {
        if (name.isBlank() || name.startsWith(".")) return true
        val lower = name.lowercase(Locale.ROOT)
        return lower == "efi" ||
            lower == "android" ||
            lower == "lost.dir" ||
            lower == "system volume information" ||
            lower == "\$recycle.bin" ||
            lower == "found.000"
    }

    private fun guessMime(fileName: String): String {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext).orEmpty()
    }

    private fun hashKey(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray())
        return bytes.take(12).joinToString("") { "%02x".format(it) }
    }
}
