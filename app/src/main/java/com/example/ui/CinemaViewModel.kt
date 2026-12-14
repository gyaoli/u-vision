package com.example.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.LastPlaybackMemory
import com.example.data.local.MediaDatabase
import com.example.data.local.PlaybackMemoryStore
import com.example.data.local.ThemePreferenceStore
import com.example.data.model.FolderCategoryGroup
import com.example.data.model.PlayerPicturePreset
import com.example.data.model.ScanProgress
import com.example.data.model.UsbDriveInfo
import com.example.data.model.UsbMediaFile
import com.example.data.repository.MediaRepository
import com.example.data.usb.MediaSearchMatcher
import com.example.data.usb.NaturalNameComparator
import com.example.data.usb.UsbHotPlugEvent
import com.example.data.usb.UsbMediaScanner
import com.example.data.usb.UsbStorageMonitor
import com.example.ui.theme.CinemaThemePreset
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ActivePlaybackSession(
    val currentMovie: UsbMediaFile,
    val playlist: List<UsbMediaFile>,
    val startFromBeginning: Boolean = false,
)

data class ResumePlaybackPrompt(
    val movie: UsbMediaFile,
    val positionMs: Long,
    val durationMs: Long,
) {
    val progressFraction: Float
        get() = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
}

data class CinemaUiState(
    val themePreset: CinemaThemePreset = CinemaThemePreset.OBSIDIAN_GOLD,
    val picturePreset: PlayerPicturePreset = PlayerPicturePreset.ORIGINAL,
    val hasDirectUsbPermission: Boolean = false,
    val isShowingSampleData: Boolean = false,
    val connectedDrives: List<UsbDriveInfo> = emptyList(),
    val allMovies: List<UsbMediaFile> = emptyList(),
    val folderGroups: List<FolderCategoryGroup> = emptyList(),
    /** Either a folder's folderKey, or ALL_MOVIES_KEY for "全部影视" */
    val selectedFolderKey: String = ALL_MOVIES_KEY,
    val searchQuery: String = "",
    val highlightedMovieUri: String? = null,
    val displayedMovies: List<UsbMediaFile> = emptyList(),
    val activePlayback: ActivePlaybackSession? = null,
    val resumePrompt: ResumePlaybackPrompt? = null,
    val scanProgress: ScanProgress = ScanProgress(),
    val statusBannerMessage: String? = null,
) {
    val selectedFolderTitle: String
        get() = if (selectedFolderKey == ALL_MOVIES_KEY) {
            "全部影视"
        } else {
            folderGroups.firstOrNull { it.folderKey == selectedFolderKey }?.folderName ?: "全部影视"
        }

    companion object {
        const val ALL_MOVIES_KEY = "__all_movies__"
    }
}

private data class LibraryNavState(
    val selectedFolderKey: String? = null,
    val searchQuery: String = "",
    val highlightedMovieUri: String? = null,
    val activePlayback: ActivePlaybackSession? = null,
    val resumePrompt: ResumePlaybackPrompt? = null,
    val statusBannerMessage: String? = null,
)

private data class RepoData(
    val hasDirectPermission: Boolean,
    val drives: List<UsbDriveInfo>,
    val files: List<UsbMediaFile>,
    val scanProgress: ScanProgress,
    val lastPlaybackMemory: LastPlaybackMemory?,
)

class CinemaViewModel(application: Application) : AndroidViewModel(application) {

    private val repository: MediaRepository = MediaRepository(
        context = application.applicationContext,
        mediaDao = MediaDatabase.getInstance(application.applicationContext).mediaDao(),
        usbMonitor = UsbStorageMonitor(application.applicationContext),
        scanner = UsbMediaScanner(application.applicationContext),
    )
    private val playbackMemoryStore = PlaybackMemoryStore(application.applicationContext)
    private val themePreferenceStore = ThemePreferenceStore(application.applicationContext)

    private val navState = MutableStateFlow(LibraryNavState())
    private var hasPresentedLaunchResumePrompt = false

    private val movieNameComparator = Comparator<UsbMediaFile> { a, b ->
        val primary = NaturalNameComparator.compare(a.displayTitle, b.displayTitle)
        if (primary != 0) primary else NaturalNameComparator.compare(a.originalFileName, b.originalFileName)
    }

    /**
     * Left-menu folder sorting:
     * 1. Real USB subfolders first (ahead of loose files sitting in USB drive root)
     * 2. Folder hierarchy path depth (top-level folders before deeply nested folders)
     * 3. Natural name order (Chinese Pinyin + embedded numbers + A-Z)
     */
    private val folderPriorityComparator = Comparator<FolderCategoryGroup> { a, b ->
        val aIsSubfolder = a.relativePath.contains('/')
        val bIsSubfolder = b.relativePath.contains('/')
        if (aIsSubfolder != bIsSubfolder) {
            return@Comparator if (aIsSubfolder) -1 else 1
        }
        val aDepth = a.relativePath.count { it == '/' }
        val bDepth = b.relativePath.count { it == '/' }
        if (aDepth != bDepth) {
            return@Comparator aDepth.compareTo(bDepth)
        }
        val nameCmp = NaturalNameComparator.compare(a.folderName, b.folderName)
        if (nameCmp != 0) nameCmp else NaturalNameComparator.compare(a.relativePath, b.relativePath)
    }

    private val repoFlow = combine(
        repository.hasDirectPermission,
        repository.connectedDrives,
        repository.allMediaFiles,
        repository.scanProgress,
        playbackMemoryStore.lastPlaybackFlow,
    ) { hasPerm, drives, files, scanProgress, lastMemory ->
        RepoData(
            hasDirectPermission = hasPerm,
            drives = drives,
            files = files,
            scanProgress = scanProgress,
            lastPlaybackMemory = lastMemory,
        )
    }

    private val prefsFlow = combine(
        themePreferenceStore.themePresetFlow,
        themePreferenceStore.picturePresetFlow,
    ) { themePreset, picturePreset ->
        themePreset to picturePreset
    }

    val uiState: StateFlow<CinemaUiState> = combine(
        repoFlow,
        navState,
        prefsFlow,
    ) { repo, nav, (themePreset, picturePreset) ->
        val realVideos = repo.files.filter { it.isVideo }
        val memory = repo.lastPlaybackMemory

        val sourceVideos = realVideos.map { video ->
            if (memory != null && matchesMemory(video, memory)) {
                val mergedPosition = maxOf(video.lastPositionMs, memory.positionMs)
                val mergedDuration = maxOf(video.durationMs, memory.durationMs)
                if (mergedPosition != video.lastPositionMs || mergedDuration != video.durationMs) {
                    video.copy(lastPositionMs = mergedPosition, durationMs = mergedDuration)
                } else {
                    video
                }
            } else {
                video
            }
        }

        // Movies sorted cleanly by natural name
        val sortedMovies = sourceVideos.sortedWith(movieNameComparator)

        // Folders prioritized first, then sorted naturally by folder name
        val folderGroups = sortedMovies
            .groupBy { it.folderPath }
            .entries
            .map { (path, folderMovies) ->
                val sample = folderMovies.first()
                FolderCategoryGroup(
                    folderKey = path,
                    driveLabel = sample.driveLabel,
                    folderName = sample.folderName,
                    relativePath = path,
                    items = folderMovies,
                )
            }
            .sortedWith(folderPriorityComparator)

        // Default selection: "全部影视" fixed at the top of the menu unless a specific folder is selected
        val resolvedSelectedKey = when {
            nav.selectedFolderKey == CinemaUiState.ALL_MOVIES_KEY -> CinemaUiState.ALL_MOVIES_KEY
            nav.selectedFolderKey != null && folderGroups.any { it.folderKey == nav.selectedFolderKey } ->
                nav.selectedFolderKey
            else -> CinemaUiState.ALL_MOVIES_KEY
        }

        val folderMovies = if (resolvedSelectedKey == CinemaUiState.ALL_MOVIES_KEY) {
            sortedMovies
        } else {
            folderGroups.firstOrNull { it.folderKey == resolvedSelectedKey }?.items.orEmpty()
        }

        val query = nav.searchQuery.trim()
        val displayedMovies = if (query.isEmpty()) {
            folderMovies
        } else {
            folderMovies.filter { movie -> MediaSearchMatcher.matches(movie, query) }
        }
        repository.prioritizeDisplayedVideos(displayedMovies.map { it.uriString })

        CinemaUiState(
            themePreset = themePreset,
            picturePreset = picturePreset,
            hasDirectUsbPermission = repo.hasDirectPermission,
            isShowingSampleData = false,
            connectedDrives = repo.drives,
            allMovies = sortedMovies,
            folderGroups = folderGroups,
            selectedFolderKey = resolvedSelectedKey,
            searchQuery = nav.searchQuery,
            highlightedMovieUri = nav.highlightedMovieUri,
            displayedMovies = displayedMovies,
            activePlayback = nav.activePlayback,
            resumePrompt = nav.resumePrompt,
            scanProgress = repo.scanProgress,
            statusBannerMessage = nav.statusBannerMessage,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = buildInitialState(),
    )

    private fun matchesMemory(movie: UsbMediaFile, memory: LastPlaybackMemory): Boolean {
        if (movie.uriString == memory.uriString) return true
        return memory.originalFileName.isNotBlank() &&
            movie.originalFileName == memory.originalFileName &&
            movie.folderName == memory.folderName
    }

    private fun buildInitialState(): CinemaUiState {
        return CinemaUiState(
            hasDirectUsbPermission = repository.hasDirectPermission.value,
            isShowingSampleData = false,
            allMovies = emptyList(),
            folderGroups = emptyList(),
            selectedFolderKey = CinemaUiState.ALL_MOVIES_KEY,
            displayedMovies = emptyList(),
        )
    }

    private var hotPlugRetryJob: Job? = null
    private var activeScanJob: Job? = null
    private var lastScanCompletedAtMs: Long = 0L
    private var lastKnownDriveIds: Set<String> = emptySet()
    private val autoRequestedUsbKeys = mutableSetOf<String>()

    init {
        repository.startUsbMonitoring(
            onUsbEvent = { event ->
                handleUsbHotPlugEvent(event)
            },
        )
        observeLaunchPlaybackMemory()
        autoScanConnectedUsbDrives(showToast = false)
    }

    /**
     * Watches persisted playback memory and the available library on cold launch.
     * As soon as the previously watched movie is present (immediately for demo data or right after
     * USB scan finishes), auto-selects its folder in the left menu, highlights it, and shows the
     * TV-remote-friendly resume dialog once per app launch.
     */
    private fun observeLaunchPlaybackMemory() {
        viewModelScope.launch {
            combine(
                playbackMemoryStore.lastPlaybackFlow,
                repository.allMediaFiles,
            ) { memory, realFiles ->
                Pair(memory, realFiles.filter { it.isVideo })
            }.collect { (memory, realVideos) ->
                if (hasPresentedLaunchResumePrompt) return@collect
                if (memory == null || !memory.isMeaningfulResume) return@collect
                if (realVideos.isEmpty()) return@collect
                if (navState.value.activePlayback != null) return@collect

                val matched = realVideos.firstOrNull { matchesMemory(it, memory) } ?: return@collect

                hasPresentedLaunchResumePrompt = true
                val effectiveDuration = memory.durationMs.coerceAtLeast(matched.durationMs)
                val restoredMovie = matched.copy(lastPositionMs = memory.positionMs)

                navState.update { state ->
                    state.copy(
                        selectedFolderKey = matched.folderPath,
                        highlightedMovieUri = matched.uriString,
                        resumePrompt = ResumePlaybackPrompt(
                            movie = restoredMovie,
                            positionMs = memory.positionMs,
                            durationMs = effectiveDuration,
                        ),
                    )
                }
            }
        }
    }

    private fun maybeAutoRequestUsbRawPermission(): Boolean {
        val candidateKey = repository.firstUnpermittedUsbRawDeviceKey() ?: return false
        if (!autoRequestedUsbKeys.add(candidateKey)) return false
        val requested = repository.requestUsbRawPermission()
        if (requested) {
            showBanner("请在系统弹窗中允许访问 U 盘")
        }
        return requested
    }

    private fun handleUsbHotPlugEvent(event: UsbHotPlugEvent) {
        hotPlugRetryJob?.cancel()
        hotPlugRetryJob = viewModelScope.launch {
            when (event) {
                UsbHotPlugEvent.USB_HARDWARE_ATTACHED -> {
                    showBanner("检测到 U 盘，正在扫描…")
                    // Android TV vold typically finishes mounting exFAT/FAT32 1.5s–4s after USB attach
                    delay(1_800L)
                    val firstCount = repository.autoScanAllConnectedUsbDrives()
                    if (firstCount > 0) {
                        showBanner("已读取 $firstCount 个文件")
                    } else {
                        delay(2_400L)
                        val secondCount = repository.autoScanAllConnectedUsbDrives()
                        if (secondCount > 0) {
                            showBanner("已读取 $secondCount 个文件")
                        } else if (!maybeAutoRequestUsbRawPermission() && !repository.hasDirectPermission.value) {
                            showBanner("检测到 U 盘，请开启存储权限")
                        }
                    }
                }
                UsbHotPlugEvent.VOLUME_MOUNTED -> {
                    if (repository.hasActiveUsbRawPartitions()) return@launch
                    delay(400L)
                    val count = repository.autoScanAllConnectedUsbDrives()
                    if (count > 0) {
                        showBanner("已刷新 $count 个文件")
                    }
                }
                UsbHotPlugEvent.VOLUME_UNMOUNTED -> {
                    if (repository.shouldSuppressVolumeUnmount()) return@launch
                    delay(400L)
                    repository.autoScanAllConnectedUsbDrives()
                    showBanner("U 盘已移除")
                }
                UsbHotPlugEvent.USB_HARDWARE_DETACHED -> {
                    repository.onUsbHardwareDetached()
                    delay(200L)
                    repository.autoScanAllConnectedUsbDrives()
                    showBanner("U 盘已移除")
                }
            }
        }
    }

    override fun onCleared() {
        runCatching { repository.stopUsbMonitoring() }
        super.onCleared()
    }

    fun onAppResumed() {
        val hadPermissionBefore = repository.hasDirectPermission.value
        val hasPermissionNow = repository.refreshPermissionState()
        val currentDriveIds = repository.refreshDrives().map { it.id }.toSet()
        if (!hadPermissionBefore && hasPermissionNow) {
            showBanner("已授权，正在扫描 U 盘…")
            autoScanConnectedUsbDrives(showToast = true, force = true)
        } else if (currentDriveIds != lastKnownDriveIds) {
            autoScanConnectedUsbDrives(showToast = false, force = true)
        }
    }

    fun authorizeSafDrive(treeUri: Uri) {
        viewModelScope.launch {
            val count = repository.authorizeAndScanTree(treeUri)
            if (count > 0) {
                showBanner("已读取 $count 个文件")
            } else {
                showBanner("目录内暂无视频")
            }
        }
    }

    fun autoScanConnectedUsbDrives(showToast: Boolean = true, force: Boolean = false) {
        if (activeScanJob?.isActive == true) return
        val now = System.currentTimeMillis()
        if (!force && now - lastScanCompletedAtMs < 3_000L) return

        activeScanJob = viewModelScope.launch {
            try {
                val totalCount = repository.autoScanAllConnectedUsbDrives()
                val drives = repository.connectedDrives.value
                lastKnownDriveIds = drives.map { it.id }.toSet()
                val promptedRaw = if (totalCount == 0) maybeAutoRequestUsbRawPermission() else false
                if (showToast && !promptedRaw) {
                    when {
                        totalCount > 0 -> showBanner("已读取 $totalCount 个文件")
                        drives.isEmpty() -> showBanner("未检测到 U 盘，请插入外接设备")
                        !repository.hasDirectPermission.value -> showBanner("请先开启存储权限")
                        else -> showBanner("扫描完成，暂无视频")
                    }
                }
            } finally {
                lastScanCompletedAtMs = System.currentTimeMillis()
            }
        }
    }

    fun selectFolder(folderKey: String) {
        navState.update { it.copy(selectedFolderKey = folderKey) }
    }

    fun selectThemePreset(preset: CinemaThemePreset) {
        viewModelScope.launch {
            themePreferenceStore.setThemePreset(preset)
        }
        showBanner("已切换「${preset.displayName}」")
    }

    fun selectPicturePreset(preset: PlayerPicturePreset) {
        viewModelScope.launch {
            themePreferenceStore.setPicturePreset(preset)
        }
    }

    fun updateSearchQuery(query: String) {
        navState.update { it.copy(searchQuery = query) }
    }

    fun clearSearchQuery() {
        navState.update { it.copy(searchQuery = "") }
    }

    fun playMovie(movie: UsbMediaFile) {
        val latestMap = uiState.value.allMovies.associateBy { it.uriString }
        val freshMovie = latestMap[movie.uriString] ?: movie
        val folderPlaylist = uiState.value.folderGroups
            .firstOrNull { it.folderKey == freshMovie.folderPath }
            ?.items
            .orEmpty()
        val currentList = if (uiState.value.searchQuery.isNotBlank() && uiState.value.displayedMovies.size <= 1) {
            folderPlaylist.ifEmpty { uiState.value.displayedMovies }
        } else {
            uiState.value.displayedMovies
        }
            .map { latestMap[it.uriString] ?: it }
            .ifEmpty { listOf(freshMovie) }
        navState.update {
            it.copy(
                selectedFolderKey = freshMovie.folderPath,
                highlightedMovieUri = freshMovie.uriString,
                resumePrompt = null,
                activePlayback = ActivePlaybackSession(
                    currentMovie = freshMovie,
                    playlist = currentList,
                    startFromBeginning = false,
                ),
            )
        }
    }

    fun confirmResumePlayback() {
        val prompt = navState.value.resumePrompt ?: return
        val folderItems = uiState.value.folderGroups
            .firstOrNull { it.folderKey == prompt.movie.folderPath }
            ?.items
            ?.takeIf { it.isNotEmpty() }
            ?: uiState.value.allMovies.ifEmpty { listOf(prompt.movie) }
        val resumeMovie = prompt.movie.copy(lastPositionMs = prompt.positionMs)

        navState.update {
            it.copy(
                selectedFolderKey = prompt.movie.folderPath,
                highlightedMovieUri = prompt.movie.uriString,
                resumePrompt = null,
                activePlayback = ActivePlaybackSession(
                    currentMovie = resumeMovie,
                    playlist = folderItems,
                    startFromBeginning = false,
                ),
            )
        }
    }

    fun dismissResumePrompt() {
        navState.update { it.copy(resumePrompt = null) }
    }

    fun switchPlayingMovie(movie: UsbMediaFile, startFromBeginning: Boolean = false) {
        val session = navState.value.activePlayback ?: return
        val latestMap = uiState.value.allMovies.associateBy { it.uriString }
        val freshMovie = latestMap[movie.uriString] ?: movie
        val refreshedPlaylist = session.playlist.map { latestMap[it.uriString] ?: it }
        navState.update {
            it.copy(
                selectedFolderKey = freshMovie.folderPath,
                highlightedMovieUri = freshMovie.uriString,
                activePlayback = session.copy(
                    currentMovie = freshMovie,
                    playlist = refreshedPlaylist,
                    startFromBeginning = startFromBeginning,
                ),
            )
        }
    }

    fun closePlayer(movie: UsbMediaFile, lastPositionMs: Long, durationMs: Long) {
        navState.update {
            it.copy(
                selectedFolderKey = movie.folderPath,
                highlightedMovieUri = movie.uriString,
                activePlayback = null,
            )
        }
        savePlaybackProgress(movie, lastPositionMs, durationMs)
    }

    fun savePlaybackProgress(movie: UsbMediaFile, positionMs: Long, durationMs: Long) {
        val clampedPos = positionMs.coerceAtLeast(0L)
        val effectiveDuration = durationMs.coerceAtLeast(movie.durationMs)
        viewModelScope.launch {
            repository.updatePlaybackProgress(
                uriString = movie.uriString,
                positionMs = clampedPos,
                durationMs = effectiveDuration,
            )
        }
        viewModelScope.launch {
            playbackMemoryStore.saveLastPlayback(
                movie = movie,
                positionMs = clampedPos,
                durationMs = effectiveDuration,
            )
        }
    }

    fun hasAllFilesSettingsActivity(): Boolean = repository.hasAllFilesSettingsActivity()

    fun resolveBestPermissionSettingsIntent(): Intent? = repository.resolveBestPermissionSettingsIntent()

    fun createAppDetailsSettingsIntent(): Intent = repository.createAppDetailsSettingsIntent()

    fun createOpenDriveIntent(): Intent = repository.createOpenDriveIntent()

    fun dismissBanner() {
        navState.update { it.copy(statusBannerMessage = null) }
    }

    fun dumpDiagnostics() {
        repository.dumpDiagnostics()
    }

    fun hasPermittedUsbRawDevice(): Boolean = repository.hasPermittedUsbRawDevice()

    fun hasDiscoverableUsbRawDevice(): Boolean = repository.hasDiscoverableUsbRawDevice()

    fun requestUsbRawPermission() {
        if (repository.hasPermittedUsbRawDevice()) {
            showBanner("USB 直读已授权，正在扫描…")
            autoScanConnectedUsbDrives(showToast = true, force = true)
        } else {
            val requested = repository.requestUsbRawPermission()
            if (requested) {
                showBanner("请在系统弹窗中允许访问 USB 设备")
            } else {
                showBanner("未检测到支持底层直读的 USB 设备")
            }
        }
    }

    fun showBanner(message: String) {
        navState.update { it.copy(statusBannerMessage = message) }
    }
}
