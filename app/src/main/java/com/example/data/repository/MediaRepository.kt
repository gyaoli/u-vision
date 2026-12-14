package com.example.data.repository

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.example.data.local.AuthorizedRootEntity
import com.example.data.local.MediaDao
import com.example.data.local.MediaFileEntity
import com.example.data.local.ProbedMetadataUpdate
import com.example.data.model.AuthorizedRoot
import com.example.data.model.ScanProgress
import com.example.data.model.UsbDriveInfo
import com.example.data.model.UsbMediaFile
import com.example.data.usb.NaturalNameComparator
import com.example.data.usb.UsbDiagnosticLogger
import com.example.data.usb.UsbHotPlugEvent
import com.example.data.usb.UsbMediaScanner
import com.example.data.usb.UsbRawHostManager
import com.example.data.usb.UsbStorageMonitor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.concurrent.ConcurrentHashMap

class MediaRepository(
    private val context: Context,
    private val mediaDao: MediaDao,
    private val usbMonitor: UsbStorageMonitor,
    private val scanner: UsbMediaScanner,
) {
    val connectedDrives: StateFlow<List<UsbDriveInfo>> = usbMonitor.drives
    val hasDirectPermission: StateFlow<Boolean> = usbMonitor.hasDirectPermission

    val authorizedRoots: Flow<List<AuthorizedRoot>> = mediaDao.observeAuthorizedRoots()
        .map { list -> list.map { it.toModel() } }

    val allMediaFiles: Flow<List<UsbMediaFile>> = mediaDao.observeAllMediaFiles()
        .map { list -> list.map { it.toModel() } }

    private val _scanProgress = MutableStateFlow(ScanProgress())
    val scanProgress: StateFlow<ScanProgress> = _scanProgress.asStateFlow()

    private val scanMutex = Mutex()
    private val probeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var rawProbeJob: Job? = null
    private val displayedOrderRanks = ConcurrentHashMap<String, Int>()
    @Volatile
    private var lastPrioritizedUris: List<String> = emptyList()

    fun prioritizeDisplayedVideos(orderedUris: List<String>) {
        if (orderedUris == lastPrioritizedUris) return
        lastPrioritizedUris = orderedUris
        displayedOrderRanks.clear()
        orderedUris.forEachIndexed { index, uri ->
            displayedOrderRanks[uri] = index
        }
    }

    fun startUsbMonitoring(onUsbEvent: (UsbHotPlugEvent) -> Unit) =
        usbMonitor.startMonitoring(onUsbEvent)

    fun stopUsbMonitoring() = usbMonitor.stopMonitoring()

    fun refreshPermissionState(): Boolean = usbMonitor.refreshPermissionState()

    fun refreshDrives(): List<UsbDriveInfo> = usbMonitor.refreshConnectedDrives()

    fun createAllFilesPermissionIntent(): Intent = usbMonitor.createAllFilesPermissionIntent()

    fun createFallbackAllFilesSettingsIntent(): Intent = usbMonitor.createFallbackAllFilesSettingsIntent()

    fun createAppDetailsSettingsIntent(): Intent = usbMonitor.createAppDetailsSettingsIntent()

    fun hasAllFilesSettingsActivity(): Boolean = usbMonitor.hasAllFilesSettingsActivity()

    fun resolveBestPermissionSettingsIntent(): Intent? = usbMonitor.resolveBestPermissionSettingsIntent()

    fun createOpenDriveIntent(targetDriveId: String? = null): Intent =
        usbMonitor.createOpenDriveIntent(targetDriveId)

    /**
     * Automatically discovers and directly scans all mounted USB drives without manual folder picking,
     * removes disconnected direct-USB entries, and refreshes any previously persisted SAF directories.
     */
    suspend fun autoScanAllConnectedUsbDrives(): Int = scanMutex.withLock {
        usbMonitor.refreshPermissionState()
        val drives = usbMonitor.refreshConnectedDrives()
        val hasMediaPermission = usbMonitor.hasMediaReadFallbackPermission()
        val readableDirectDrives = drives.filter {
            it.isMounted && it.canDirectRead && !it.directoryPath.isNullOrBlank()
        }
        val mediaStoreRootKey = "${UsbMediaScanner.DIRECT_USB_ROOT_PREFIX}mediastore_all"
        val usbRawRootKey = "${UsbMediaScanner.DIRECT_USB_ROOT_PREFIX}usbraw_all"
        val canUseMediaStore = hasMediaPermission && drives.any { it.isMounted }
        if (UsbRawHostManager.discoverMassStorageDevices(context).isEmpty()) {
            UsbRawHostManager.onUsbHardwareDetached(context)
        }
        val canUseUsbRaw = UsbRawHostManager.hasUsablePermittedDevice(context)

        UsbDiagnosticLogger.log(
            "REPO",
            "autoScan drives=${drives.size} directReadable=${readableDirectDrives.size} hasMediaPerm=$hasMediaPermission canMS=$canUseMediaStore canRaw=$canUseUsbRaw",
        )

        val activeDirectKeys = readableDirectDrives.map { drive ->
            "${UsbMediaScanner.DIRECT_USB_ROOT_PREFIX}${drive.directoryPath}"
        }.toMutableSet().apply {
            if (canUseMediaStore) add(mediaStoreRootKey)
            if (canUseUsbRaw) add(usbRawRootKey)
        }

        // Clean up unplugged direct USB roots so the poster wall stays accurate
        val existingRoots = mediaDao.getAuthorizedRootsSnapshot()
        for (root in existingRoots) {
            if (root.uriString.startsWith(UsbMediaScanner.DIRECT_USB_ROOT_PREFIX) &&
                root.uriString !in activeDirectKeys
            ) {
                mediaDao.deleteMediaFilesForRoot(root.uriString)
                mediaDao.deleteRoot(root.uriString)
            }
        }

        val persistedSafRoots = existingRoots.filter {
            !it.uriString.startsWith(UsbMediaScanner.DIRECT_USB_ROOT_PREFIX) &&
                it.uriString != UsbMediaScanner.SINGLE_VIDEO_ROOT_KEY
        }

        if (readableDirectDrives.isEmpty() && !canUseMediaStore && !canUseUsbRaw && persistedSafRoots.isEmpty()) {
            return@withLock 0
        }

        _scanProgress.value = ScanProgress(isScanning = true)
        var totalFound = 0
        var directVideoCount = 0
        var mediaStoreVideoCount = 0
        var safVideoCount = 0
        return@withLock try {
            for (drive in readableDirectDrives) {
                val path = drive.directoryPath ?: continue
                val rootKey = "${UsbMediaScanner.DIRECT_USB_ROOT_PREFIX}$path"
                val scannedItems = scanner.scanDirectDirectory(
                    rootDir = File(path),
                    driveLabel = drive.label,
                    rootKey = rootKey,
                ) { progress ->
                    _scanProgress.value = progress
                }
                directVideoCount += scannedItems.count { it.isVideo }
                val now = System.currentTimeMillis()
                val rootEntity = AuthorizedRootEntity(
                    uriString = rootKey,
                    displayName = drive.label,
                    addedAt = now,
                    lastScannedAt = now,
                    totalFiles = scannedItems.size,
                    totalVideos = scannedItems.count { it.isVideo },
                )
                mediaDao.replaceMediaForRoot(
                    root = rootEntity,
                    items = scannedItems.map(MediaFileEntity::fromModel),
                )
                totalFound += scannedItems.size
            }

            if (directVideoCount == 0 && canUseMediaStore) {
                val viaMediaStore = scanner.scanAllExternalMediaStoreVideos(
                    drives = drives,
                    rootKey = mediaStoreRootKey,
                ) { progress ->
                    _scanProgress.value = progress
                }
                val now = System.currentTimeMillis()
                val rootEntity = AuthorizedRootEntity(
                    uriString = mediaStoreRootKey,
                    displayName = "外接存储",
                    addedAt = now,
                    lastScannedAt = now,
                    totalFiles = viaMediaStore.size,
                    totalVideos = viaMediaStore.count { it.isVideo },
                )
                mediaDao.replaceMediaForRoot(
                    root = rootEntity,
                    items = viaMediaStore.map(MediaFileEntity::fromModel),
                )
                mediaStoreVideoCount = viaMediaStore.count { it.isVideo }
                totalFound += viaMediaStore.size
            } else if (directVideoCount > 0) {
                mediaDao.deleteMediaFilesForRoot(mediaStoreRootKey)
                mediaDao.deleteRoot(mediaStoreRootKey)
            }

            for (safRoot in persistedSafRoots) {
                val treeUri = Uri.parse(safRoot.uriString)
                val (driveLabel, scannedItems) = scanner.scanDocumentTree(treeUri) { progress ->
                    _scanProgress.value = progress
                }
                val now = System.currentTimeMillis()
                val rootEntity = AuthorizedRootEntity(
                    uriString = safRoot.uriString,
                    displayName = driveLabel,
                    addedAt = safRoot.addedAt,
                    lastScannedAt = now,
                    totalFiles = scannedItems.size,
                    totalVideos = scannedItems.count { it.isVideo },
                )
                mediaDao.replaceMediaForRoot(
                    root = rootEntity,
                    items = scannedItems.map(MediaFileEntity::fromModel),
                )
                safVideoCount += scannedItems.count { it.isVideo }
                totalFound += scannedItems.size
            }

            if (directVideoCount == 0 && mediaStoreVideoCount == 0 && safVideoCount == 0 && canUseUsbRaw) {
                val viaRaw = UsbRawHostManager.scanPermittedDevices(
                    context = context,
                    rootKey = usbRawRootKey,
                ) { progress ->
                    _scanProgress.value = progress
                }
                val now = System.currentTimeMillis()
                val rootEntity = AuthorizedRootEntity(
                    uriString = usbRawRootKey,
                    displayName = "USB 底层直读",
                    addedAt = now,
                    lastScannedAt = now,
                    totalFiles = viaRaw.size,
                    totalVideos = viaRaw.count { it.isVideo },
                )
                mediaDao.replaceMediaForRoot(
                    root = rootEntity,
                    items = viaRaw.map(MediaFileEntity::fromModel),
                )
                usbMonitor.refreshConnectedDrives()
                totalFound += viaRaw.size
                val mergedRawVideos = mediaDao.getMediaFilesForRoot(usbRawRootKey).map { it.toModel() }
                startBackgroundUsbRawProbe(mergedRawVideos)
            } else if (directVideoCount > 0 || mediaStoreVideoCount > 0 || safVideoCount > 0) {
                rawProbeJob?.cancel()
                mediaDao.deleteMediaFilesForRoot(usbRawRootKey)
                mediaDao.deleteRoot(usbRawRootKey)
            }
            totalFound
        } finally {
            _scanProgress.value = ScanProgress(isScanning = false)
        }
    }

    suspend fun authorizeAndScanTree(treeUri: Uri): Int = scanMutex.withLock {
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }
        _scanProgress.value = ScanProgress(isScanning = true)
        return@withLock try {
            val (driveLabel, scannedItems) = scanner.scanDocumentTree(treeUri) { progress ->
                _scanProgress.value = progress
            }
            val now = System.currentTimeMillis()
            val rootEntity = AuthorizedRootEntity(
                uriString = treeUri.toString(),
                displayName = driveLabel,
                addedAt = now,
                lastScannedAt = now,
                totalFiles = scannedItems.size,
                totalVideos = scannedItems.count { it.isVideo },
            )
            mediaDao.replaceMediaForRoot(
                root = rootEntity,
                items = scannedItems.map(MediaFileEntity::fromModel),
            )
            scannedItems.size
        } finally {
            _scanProgress.value = ScanProgress(isScanning = false)
        }
    }

    suspend fun importSingleVideo(uri: Uri): UsbMediaFile {
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }
        val mediaFile = scanner.parseSingleDocumentUri(uri)
        mediaDao.upsertMediaFile(MediaFileEntity.fromModel(mediaFile))
        return mediaFile
    }

    suspend fun removeAuthorizedRoot(uriString: String) {
        if (!uriString.startsWith(UsbMediaScanner.DIRECT_USB_ROOT_PREFIX)) {
            runCatching {
                context.contentResolver.releasePersistableUriPermission(
                    Uri.parse(uriString),
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
        }
        mediaDao.deleteMediaFilesForRoot(uriString)
        mediaDao.deleteRoot(uriString)
    }

    suspend fun updatePlaybackProgress(uriString: String, positionMs: Long, durationMs: Long = 0L) {
        mediaDao.updatePlaybackProgress(
            uriString = uriString,
            positionMs = positionMs.coerceAtLeast(0L),
            durationMs = durationMs.coerceAtLeast(0L),
            playedAt = System.currentTimeMillis(),
        )
    }

    fun clearThumbnailCache() {
        scanner.clearPosterCache()
    }

    fun dumpDiagnostics() {
        UsbDiagnosticLogger.dumpSystemSnapshot(context, usbMonitor)
    }

    private fun startBackgroundUsbRawProbe(videos: List<UsbMediaFile>) {
        rawProbeJob?.cancel()
        val remaining = LinkedHashMap<String, UsbMediaFile>()
        videos
            .filter {
                it.isVideo && (
                    it.posterPath.isNullOrBlank() ||
                        !File(it.posterPath).exists() ||
                        it.durationMs <= 0L
                    )
            }
            .forEach { remaining[it.uriString] = it }
        if (remaining.isEmpty()) return

        val posterCacheDir = File(context.cacheDir, "usb_posters").apply { mkdirs() }
        val batchSize = 4
        val intraItemYieldMs = 60L
        val interBatchPauseMs = 350L

        val probeOrderComparator = compareBy<UsbMediaFile> {
            !it.posterPath.isNullOrBlank() && File(it.posterPath).exists()
        }.thenBy {
            displayedOrderRanks[it.uriString] ?: Int.MAX_VALUE
        }.thenComparator { a, b ->
            val primary = NaturalNameComparator.compare(a.displayTitle, b.displayTitle)
            if (primary != 0) primary else NaturalNameComparator.compare(a.originalFileName, b.originalFileName)
        }

        rawProbeJob = probeScope.launch {
            while (remaining.isNotEmpty() && UsbRawHostManager.hasActivePartitions()) {
                while (UsbRawHostManager.isPlaybackBusy()) {
                    delay(600L)
                }
                if (!UsbRawHostManager.hasActivePartitions()) break

                val batch = remaining.values
                    .sortedWith(probeOrderComparator)
                    .take(batchSize)
                if (batch.isEmpty()) break

                val batchUpdates = ArrayList<ProbedMetadataUpdate>(batch.size)
                for (video in batch) {
                    if (UsbRawHostManager.isPlaybackBusy() || !UsbRawHostManager.hasActivePartitions()) {
                        break
                    }
                    val probed = UsbRawHostManager.probeUsbRawVideo(
                        uriString = video.uriString,
                        originalFileName = video.originalFileName,
                        folderPath = video.folderPath,
                        posterCacheDir = posterCacheDir,
                    )
                    if (UsbRawHostManager.isPlaybackBusy() && (probed == null || probed.posterPath == null)) {
                        break
                    }
                    remaining.remove(video.uriString)
                    if (probed != null) {
                        batchUpdates += ProbedMetadataUpdate(
                            uriString = video.uriString,
                            durationMs = probed.durationMs,
                            width = probed.width,
                            height = probed.height,
                            resolutionBadge = probed.resolutionBadge,
                            posterPath = probed.posterPath,
                        )
                    }
                    delay(intraItemYieldMs)
                }

                if (batchUpdates.isNotEmpty()) {
                    mediaDao.updateProbedVideoMetadataBatch(batchUpdates)
                }
                if (remaining.isNotEmpty() && !UsbRawHostManager.isPlaybackBusy()) {
                    delay(interBatchPauseMs)
                }
            }
        }
    }

    fun requestUsbRawPermission(): Boolean = UsbRawHostManager.requestPermissionForNextDevice(context)

    fun hasPermittedUsbRawDevice(): Boolean = UsbRawHostManager.hasAnyPermittedDevice(context)

    fun hasDiscoverableUsbRawDevice(): Boolean = UsbRawHostManager.discoverMassStorageDevices(context).isNotEmpty()

    fun hasUnpermittedUsbRawCandidate(): Boolean = UsbRawHostManager.hasUnpermittedUsbRawCandidate(context)

    fun firstUnpermittedUsbRawDeviceKey(): String? = UsbRawHostManager.firstUnpermittedDeviceKey(context)

    fun hasActiveUsbRawPartitions(): Boolean = UsbRawHostManager.hasActivePartitions()

    fun shouldSuppressVolumeUnmount(): Boolean = UsbRawHostManager.shouldSuppressSystemVolumeUnmount(context)

    fun onUsbHardwareDetached() {
        rawProbeJob?.cancel()
        UsbRawHostManager.onUsbHardwareDetached(context)
    }
}
