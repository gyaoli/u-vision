package com.example.ui

import android.Manifest
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.usb.UsbManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.R
import com.example.data.usb.MediaFilenameParser
import com.example.data.usb.UsbDiagnosticLogger
import com.example.data.usb.UsbRawHostManager
import com.example.ui.components.SpecBadge
import com.example.ui.components.TvActionButton
import com.example.ui.screens.TvLibraryScreen
import com.example.ui.screens.VideoPlayerScreen
import com.example.ui.theme.CinemaAccent
import com.example.ui.theme.CinemaAccentSoft
import com.example.ui.theme.CinemaCanvas
import com.example.ui.theme.CinemaDivider
import com.example.ui.theme.CinemaSidebar
import com.example.ui.theme.CinemaSurfaceSoft
import com.example.ui.theme.CinemaThemePreset
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.StarCineTvTheme
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlinx.coroutines.delay

@Composable
fun StarCineTvApp(
    viewModel: CinemaViewModel = viewModel(),
    onThemeBrightnessChanged: (Boolean) -> Unit = {},
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val lifecycleOwner = LocalLifecycleOwner.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(uiState.themePreset) {
        onThemeBrightnessChanged(uiState.themePreset.palette.isDark)
    }

    var hasAutoPromptedPermission by rememberSaveable { mutableStateOf(false) }
    var hasLegacyPermissionAttempted by rememberSaveable { mutableStateOf(false) }
    var showPermissionPromptDialog by remember { mutableStateOf(false) }
    var showThemePickerDialog by remember { mutableStateOf(false) }
    var showDiagnosticLogDialog by remember { mutableStateOf(false) }

    val supportsSystemAllFilesSettings = remember(context) {
        viewModel.hasAllFilesSettingsActivity()
    }

    // Dismiss in-app permission dialog automatically once permission is granted
    LaunchedEffect(uiState.hasDirectUsbPermission) {
        if (uiState.hasDirectUsbPermission) {
            showPermissionPromptDialog = false
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.onAppResumed()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (intent?.action != UsbRawHostManager.ACTION_USB_RAW_PERMISSION) return
                val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                UsbDiagnosticLogger.log("USB_RAW", "permission broadcast granted=$granted")
                if (granted) {
                    showPermissionPromptDialog = false
                    viewModel.showBanner("USB 直读已授权，正在扫描…")
                    viewModel.autoScanConnectedUsbDrives(showToast = true, force = true)
                } else {
                    viewModel.showBanner("未获得 USB 设备访问权限")
                }
            }
        }
        ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(UsbRawHostManager.ACTION_USB_RAW_PERMISSION),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        onDispose { runCatching { context.unregisterReceiver(receiver) } }
    }

    // Android 7.0–10 (API 24–29): Standard runtime storage permission launcher
    val legacyStoragePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasLegacyPermissionAttempted = true
        if (granted) {
            showPermissionPromptDialog = false
            viewModel.showBanner("已授权，正在扫描 U 盘…")
            viewModel.autoScanConnectedUsbDrives(showToast = true, force = true)
        } else {
            viewModel.showBanner("未获存储权限，请在设置中开启")
        }
    }

    // Runtime media permission fallback for stripped-down Android 11–16 TV ROMs without All-Files or SAF UI
    val mediaFallbackPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        if (grants.values.any { it }) {
            showPermissionPromptDialog = false
            viewModel.showBanner("已授权，正在扫描 U 盘…")
            viewModel.autoScanConnectedUsbDrives(showToast = true, force = true)
        } else {
            viewModel.showBanner("未获媒体权限，请在设置中开启")
        }
    }

    val requestRuntimeMediaFallbackPermissions: () -> Unit = {
        val perms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            arrayOf(
                Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_MEDIA_IMAGES,
            )
        } else {
            arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        runCatching { mediaFallbackPermissionLauncher.launch(perms) }
            .onFailure { viewModel.showBanner("设备不支持系统授权页") }
    }

    // SAF USB tree fallback launcher (for restricted Android 11+ TV ROMs without All-Files settings screen)
    val safDriveLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        UsbRawHostManager.isSafPickerActive = false
        val treeUri = result.data?.data
        if (treeUri != null) {
            showPermissionPromptDialog = false
            viewModel.authorizeSafDrive(treeUri)
        }
    }

    val openSafDriveAuthorization: () -> Unit = {
        UsbRawHostManager.isSafPickerActive = true
        runCatching { safDriveLauncher.launch(viewModel.createOpenDriveIntent()) }
            .onFailure {
                UsbRawHostManager.isSafPickerActive = false
                requestRuntimeMediaFallbackPermissions()
            }
    }

    val openSystemPermissionSettings: () -> Unit = {
        val intent = viewModel.resolveBestPermissionSettingsIntent()
        if (intent != null) {
            runCatching { context.startActivity(intent) }
                .onFailure {
                    // Fallback to SAF drive authorization on stripped-down Android TV boxes
                    openSafDriveAuthorization()
                }
        } else {
            openSafDriveAuthorization()
        }
    }

    val requestDirectUsbPermission: () -> Unit = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // Android 11–16 (API 30–36): TVs usually have no "All files access" switch, so ask for the
            // standard runtime media permission first (system dialog works with the TV remote).
            showPermissionPromptDialog = false
            val mediaPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                Manifest.permission.READ_MEDIA_VIDEO
            } else {
                Manifest.permission.READ_EXTERNAL_STORAGE
            }
            val mediaGranted = ContextCompat.checkSelfPermission(context, mediaPermission) ==
                PackageManager.PERMISSION_GRANTED
            if (!mediaGranted) {
                requestRuntimeMediaFallbackPermissions()
            } else if (supportsSystemAllFilesSettings) {
                openSystemPermissionSettings()
            } else if (viewModel.hasDiscoverableUsbRawDevice()) {
                viewModel.requestUsbRawPermission()
            } else {
                openSafDriveAuthorization()
            }
        } else {
            // Android 7.0–10 (API 24–29): Pop system permission dialog; if permanently denied, open App Settings
            val canShowSystemDialog = !hasLegacyPermissionAttempted ||
                (activity != null && ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.READ_EXTERNAL_STORAGE))
            if (canShowSystemDialog) {
                legacyStoragePermissionLauncher.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
            } else {
                runCatching { context.startActivity(viewModel.createAppDetailsSettingsIntent()) }
                    .onFailure { viewModel.showBanner("请在系统设置中为本应用开启存储权限") }
            }
        }
    }

    // Automatically prompt for storage authorization on app launch whenever not yet granted (Android 7.0–16)
    LaunchedEffect(Unit) {
        if (!uiState.hasDirectUsbPermission && !hasAutoPromptedPermission) {
            hasAutoPromptedPermission = true
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                // Android 11+ has no native runtime popup for All-Files access:
                // show a clean TV-remote-focused authorization prompt immediately on launch
                showPermissionPromptDialog = true
            } else {
                // Android 7.0–10: immediately trigger the native Android system permission dialog
                legacyStoragePermissionLauncher.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
            }
        }
    }

    LaunchedEffect(uiState.statusBannerMessage) {
        if (uiState.statusBannerMessage != null) {
            delay(3_200L)
            viewModel.dismissBanner()
        }
    }

    StarCineTvTheme(themePreset = uiState.themePreset) {
        val activePlayback = uiState.activePlayback
        if (activePlayback != null) {
            VideoPlayerScreen(
                session = activePlayback,
                picturePreset = uiState.picturePreset,
                onSelectPicturePreset = viewModel::selectPicturePreset,
                onSwitchMovie = { movie, fromStart -> viewModel.switchPlayingMovie(movie, fromStart) },
                onSaveProgress = viewModel::savePlaybackProgress,
                onClose = viewModel::closePlayer,
            )
            return@StarCineTvTheme
        }

        Box(modifier = Modifier.fillMaxSize()) {
            TvLibraryScreen(
                uiState = uiState,
                onSelectFolder = viewModel::selectFolder,
                onUpdateSearchQuery = viewModel::updateSearchQuery,
                onClearSearchQuery = viewModel::clearSearchQuery,
                onPlayMovie = viewModel::playMovie,
                onRescanUsb = { viewModel.autoScanConnectedUsbDrives(showToast = true, force = true) },
                onOpenThemePicker = { showThemePickerDialog = true },
                onPickSafDrive = openSafDriveAuthorization,
                onRequestPermission = requestDirectUsbPermission,
                onRequestUsbRawAccess = viewModel::requestUsbRawPermission,
                onOpenDiagnosticLog = {
                    viewModel.dumpDiagnostics()
                    showDiagnosticLogDialog = true
                },
            )

            // Android 11+ Launch-Time TV-Remote Authorization Dialog
            if (showDiagnosticLogDialog) {
                DiagnosticLogDialog(
                    onRefresh = {
                        viewModel.dumpDiagnostics()
                        viewModel.autoScanConnectedUsbDrives(showToast = false, force = true)
                    },
                    onDismiss = { showDiagnosticLogDialog = false },
                )
            } else if (showPermissionPromptDialog && !uiState.hasDirectUsbPermission) {
                UsbPermissionRequestOverlay(
                    supportsSystemAllFilesSettings = supportsSystemAllFilesSettings,
                    onAuthorizeDirect = requestDirectUsbPermission,
                    onDismiss = { showPermissionPromptDialog = false },
                )
            } else if (showThemePickerDialog) {
                ThemePickerDialog(
                    activePreset = uiState.themePreset,
                    onSelectPreset = { preset ->
                        viewModel.selectThemePreset(preset)
                        showThemePickerDialog = false
                    },
                    onDismiss = { showThemePickerDialog = false },
                )
            } else if (uiState.resumePrompt != null) {
                // Launch-Time Playback Memory Resume Dialog (shown cleanly once permission modal isn't open)
                ResumePlaybackDialog(
                    prompt = uiState.resumePrompt!!,
                    onResume = viewModel::confirmResumePlayback,
                    onDismiss = viewModel::dismissResumePrompt,
                )
            }

            var displayedBannerText by remember { mutableStateOf("") }
            LaunchedEffect(uiState.statusBannerMessage) {
                uiState.statusBannerMessage?.let { displayedBannerText = it }
            }

            AnimatedVisibility(
                visible = uiState.statusBannerMessage != null,
                enter = fadeIn(tween(220)) + slideInVertically(
                    initialOffsetY = { -it / 2 },
                    animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.82f),
                ),
                exit = fadeOut(tween(180)) + slideOutVertically(
                    targetOffsetY = { -it / 2 },
                    animationSpec = tween(180),
                ),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(top = 18.dp, start = 24.dp, end = 24.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = CinemaSurfaceSoft.copy(alpha = 0.94f),
                    border = BorderStroke(1.dp, CinemaAccent.copy(alpha = 0.25f)),
                    tonalElevation = 0.dp,
                    shadowElevation = 12.dp,
                    modifier = Modifier
                        .widthIn(max = 460.dp)
                        .testTag("status_banner_toast"),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(CinemaAccent),
                        )
                        Text(
                            text = displayedBannerText,
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun UsbPermissionRequestOverlay(
    supportsSystemAllFilesSettings: Boolean,
    onAuthorizeDirect: () -> Unit,
    onDismiss: () -> Unit,
) {
    val primaryFocusRequester = remember { FocusRequester() }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
        ),
    ) {
        LaunchedEffect(Unit) {
            delay(80L)
            runCatching { primaryFocusRequester.requestFocus() }
        }

        Surface(
            shape = RoundedCornerShape(16.dp),
            color = CinemaSidebar,
            border = BorderStroke(1.dp, CinemaDivider),
            shadowElevation = 12.dp,
            modifier = Modifier
                .padding(horizontal = 32.dp)
                .widthIn(max = 460.dp)
                .fillMaxWidth()
                .testTag("usb_permission_request_dialog"),
        ) {
            Column(
                modifier = Modifier.padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(CinemaAccentSoft),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Usb,
                        contentDescription = null,
                        tint = CinemaAccent,
                        modifier = Modifier.size(26.dp),
                    )
                }

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "需要存储权限",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = TextPrimary,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = "仅用于读取 U 盘影视",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        textAlign = TextAlign.Center,
                    )
                }

                Text(
                    text = if (supportsSystemAllFilesSettings) {
                        "授权后可自动扫描 U 盘文件夹与影片。"
                    } else {
                        "授权后可自动读取 U 盘中的目录与影片。"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary,
                    textAlign = TextAlign.Center,
                )

                Spacer(modifier = Modifier.height(4.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TvActionButton(
                        text = "去授权",
                        onClick = onAuthorizeDirect,
                        icon = Icons.Rounded.LockOpen,
                        primary = true,
                        darkSurface = false,
                        testTag = "dialog_grant_permission_button",
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .focusRequester(primaryFocusRequester),
                    )

                    TvActionButton(
                        text = "稍后",
                        onClick = onDismiss,
                        primary = false,
                        darkSurface = false,
                        testTag = "dialog_dismiss_permission_button",
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun ResumePlaybackDialog(
    prompt: ResumePlaybackPrompt,
    onResume: () -> Unit,
    onDismiss: () -> Unit,
) {
    val resumeFocusRequester = remember { FocusRequester() }
    val episodeBadge = remember(prompt.movie.displayTitle, prompt.movie.originalFileName, prompt.movie.seasonEpisodeTag) {
        MediaFilenameParser.extractEpisodeDisplayLabel(
            displayTitle = prompt.movie.displayTitle,
            originalFileName = prompt.movie.originalFileName,
            seasonEpisodeTag = prompt.movie.seasonEpisodeTag,
        )
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
        ),
    ) {
        LaunchedEffect(Unit) {
            delay(80L)
            runCatching { resumeFocusRequester.requestFocus() }
        }

        Surface(
            shape = RoundedCornerShape(16.dp),
            color = CinemaSidebar,
            border = BorderStroke(1.dp, CinemaDivider),
            shadowElevation = 12.dp,
            modifier = Modifier
                .padding(horizontal = 32.dp)
                .widthIn(max = 480.dp)
                .fillMaxWidth()
                .testTag("resume_playback_dialog"),
        ) {
            Column(
                modifier = Modifier.padding(28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(CinemaAccentSoft),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.History,
                            contentDescription = null,
                            tint = CinemaAccent,
                            modifier = Modifier.size(26.dp),
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "继续播放",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            color = TextPrimary,
                        )
                        Text(
                            text = "目录：${prompt.movie.folderName}",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(CinemaSurfaceSoft)
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = prompt.movie.displayTitle,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = TextPrimary,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (!episodeBadge.isNullOrBlank()) {
                            SpecBadge(text = episodeBadge, accent = true, darkSurface = false)
                        }
                    }

                    val timeSummary = if (prompt.durationMs > 0L) {
                        "上次看到 ${MediaFilenameParser.formatDuration(prompt.positionMs)} / ${MediaFilenameParser.formatDuration(prompt.durationMs)}"
                    } else {
                        "上次看到 ${MediaFilenameParser.formatDuration(prompt.positionMs)}"
                    }
                    Text(
                        text = timeSummary,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = CinemaAccent,
                    )

                    if (prompt.durationMs > 0L) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(5.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(CinemaDivider),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(prompt.progressFraction)
                                    .height(5.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(CinemaAccent),
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(2.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TvActionButton(
                        text = "继续",
                        onClick = onResume,
                        icon = Icons.Rounded.PlayArrow,
                        primary = true,
                        darkSurface = false,
                        testTag = "dialog_resume_play_button",
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .focusRequester(resumeFocusRequester),
                    )

                    TvActionButton(
                        text = "取消",
                        onClick = onDismiss,
                        primary = false,
                        darkSurface = false,
                        testTag = "dialog_resume_dismiss_button",
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun ThemePickerDialog(
    activePreset: CinemaThemePreset,
    onSelectPreset: (CinemaThemePreset) -> Unit,
    onDismiss: () -> Unit,
) {
    val activeFocusRequester = remember { FocusRequester() }
    val presets = remember { CinemaThemePreset.entries }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = true,
            usePlatformDefaultWidth = false,
        ),
    ) {
        LaunchedEffect(Unit) {
            delay(80L)
            runCatching { activeFocusRequester.requestFocus() }
        }

        Surface(
            shape = RoundedCornerShape(18.dp),
            color = CinemaSidebar,
            border = BorderStroke(1.dp, CinemaDivider),
            shadowElevation = 16.dp,
            modifier = Modifier
                .padding(horizontal = 32.dp)
                .widthIn(max = 720.dp)
                .fillMaxWidth()
                .testTag("theme_picker_dialog"),
        ) {
            Column(
                modifier = Modifier.padding(26.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(CinemaAccentSoft),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Palette,
                            contentDescription = null,
                            tint = CinemaAccent,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = stringResource(R.string.theme_dialog_title),
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            color = TextPrimary,
                        )
                        Text(
                            text = stringResource(R.string.theme_dialog_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                        )
                    }
                }

                // 3x2 Grid of flagship color schemes
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    presets.chunked(3).forEach { rowPresets ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            rowPresets.forEach { preset ->
                                ThemePresetOptionCard(
                                    preset = preset,
                                    isSelected = preset == activePreset,
                                    onClick = { onSelectPreset(preset) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .then(
                                            if (preset == activePreset) {
                                                Modifier.focusRequester(activeFocusRequester)
                                            } else {
                                                Modifier
                                            },
                                        ),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ThemePresetOptionCard(
    preset: CinemaThemePreset,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isFocused) 1.045f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.74f),
        label = "theme_card_scale",
    )
    val shadowElev by animateDpAsState(
        targetValue = if (isFocused) 8.dp else 0.dp,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "theme_card_elev",
    )
    val preview = preset.palette

    Column(
        modifier = modifier
            .zIndex(if (isFocused) 2f else 0f)
            .scale(scale)
            .shadow(
                elevation = shadowElev,
                shape = RoundedCornerShape(14.dp),
                ambientColor = preview.accent.copy(alpha = 0.35f),
                spotColor = preview.accent.copy(alpha = 0.45f),
            )
            .testTag("theme_option_${preset.id}")
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(14.dp))
            .background(preview.canvas)
            .border(
                width = when {
                    isFocused -> 2.5.dp
                    isSelected -> 2.dp
                    else -> 1.dp
                },
                color = when {
                    isFocused -> preview.accent
                    isSelected -> preview.accent.copy(alpha = 0.75f)
                    else -> preview.divider
                },
                shape = RoundedCornerShape(14.dp),
            )
            .onKeyEvent { event ->
                val isOkKey = event.key == Key.DirectionCenter || event.key == Key.Enter || event.key == Key.NumPadEnter
                if (!isOkKey) return@onKeyEvent false
                when (event.type) {
                    KeyEventType.KeyDown -> true
                    KeyEventType.KeyUp -> {
                        onClick()
                        true
                    }
                    else -> false
                }
            }
            .clickable(
                interactionSource = interactionSource,
                indication = androidx.compose.material3.ripple(color = preview.accent),
                onClick = onClick,
            )
            .focusable(interactionSource = interactionSource)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Mini UI preview bar simulating sidebar + poster wall + focal accent
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(
                    modifier = Modifier
                        .size(16.dp)
                        .clip(CircleShape)
                        .background(preview.canvas)
                        .border(1.dp, preview.divider, CircleShape),
                )
                Box(
                    modifier = Modifier
                        .size(16.dp)
                        .clip(CircleShape)
                        .background(preview.sidebar)
                        .border(1.dp, preview.divider, CircleShape),
                )
                Box(
                    modifier = Modifier
                        .size(16.dp)
                        .clip(CircleShape)
                        .background(preview.surfaceSoft)
                        .border(1.dp, preview.divider, CircleShape),
                )
                Box(
                    modifier = Modifier
                        .size(16.dp)
                        .clip(CircleShape)
                        .background(preview.accent),
                )
            }

            if (isSelected) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = preview.accent,
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = preset.displayName,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = preview.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = preset.tagline,
                style = MaterialTheme.typography.bodySmall,
                color = preview.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun DiagnosticLogDialog(
    onRefresh: () -> Unit,
    onDismiss: () -> Unit,
) {
    val logs by UsbDiagnosticLogger.logs.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    val closeFocusRequester = remember { FocusRequester() }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = true,
            usePlatformDefaultWidth = false,
        ),
    ) {
        LaunchedEffect(Unit) {
            delay(80L)
            runCatching { closeFocusRequester.requestFocus() }
        }
        LaunchedEffect(logs.size) {
            if (logs.isNotEmpty()) {
                listState.scrollToItem(logs.lastIndex)
            }
        }

        Surface(
            shape = RoundedCornerShape(16.dp),
            color = CinemaSidebar,
            border = BorderStroke(1.dp, CinemaDivider),
            shadowElevation = 16.dp,
            modifier = Modifier
                .padding(horizontal = 28.dp, vertical = 20.dp)
                .widthIn(max = 840.dp)
                .fillMaxWidth()
                .testTag("diagnostic_log_dialog"),
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.BugReport,
                        contentDescription = null,
                        tint = CinemaAccent,
                        modifier = Modifier.size(22.dp),
                    )
                    Text(
                        text = "U 盘读取诊断日志",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = TextPrimary,
                    )
                }

                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(300.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(CinemaCanvas)
                        .border(1.dp, CinemaDivider, RoundedCornerShape(10.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (logs.isEmpty()) {
                        item {
                            Text(
                                text = "暂无日志，请点击「重新检测」",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                            )
                        }
                    } else {
                        items(logs) { line ->
                            Text(
                                text = line,
                                fontFamily = JetBrainsMonoFontFamily,
                                style = MaterialTheme.typography.bodySmall,
                                color = TextPrimary,
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    TvActionButton(
                        text = "重新检测",
                        onClick = onRefresh,
                        primary = true,
                        darkSurface = false,
                        testTag = "log_refresh_button",
                        modifier = Modifier.weight(1f),
                    )
                    TvActionButton(
                        text = "关闭",
                        onClick = onDismiss,
                        primary = false,
                        darkSurface = false,
                        testTag = "log_close_button",
                        modifier = Modifier
                            .weight(1f)
                            .focusRequester(closeFocusRequester),
                    )
                }
            }
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
