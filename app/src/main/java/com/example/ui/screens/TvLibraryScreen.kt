package com.example.ui.screens

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.launch
import com.example.R
import com.example.data.model.FolderCategoryGroup
import com.example.data.model.UsbMediaFile
import com.example.data.usb.MediaFilenameParser
import com.example.ui.CinemaUiState
import com.example.ui.components.FlatMoviePosterCard
import com.example.ui.components.SpecBadge
import com.example.ui.components.TvActionButton
import com.example.ui.components.TvPosterSkeletonGrid
import com.example.ui.theme.CinemaAccent
import com.example.ui.theme.CinemaAccentSoft
import com.example.ui.theme.CinemaCanvas
import com.example.ui.theme.CinemaDivider
import com.example.ui.theme.CinemaSidebar
import com.example.ui.theme.CinemaSurfaceSoft
import com.example.ui.theme.EmeraldUsb
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

/**
 * Keeps TV-remote-focused items 100% visible inside the viewport with generous top/bottom margins
 * so poster cards (including their bottom title & focus scale ring) are never clipped off-screen.
 */
@OptIn(ExperimentalFoundationApi::class)
private object TvComfortBringIntoViewSpec : BringIntoViewSpec {
    override fun calculateScrollDistance(
        offset: Float,
        size: Float,
        containerSize: Float,
    ): Float {
        if (containerSize <= 0f || size <= 0f) return 0f
        val safeMargin = minOf(containerSize * 0.14f, 56f)
        if (size + safeMargin * 2f >= containerSize) {
            return offset - (containerSize - size) / 2f
        }
        val trailingEdge = offset + size
        return when {
            offset < safeMargin -> offset - safeMargin
            trailingEdge > containerSize - safeMargin -> trailingEdge - (containerSize - safeMargin)
            else -> 0f
        }
    }
}

/**
 * Clean, airy, spacious two-pane Android TV layout:
 * - Left pane: crisp white USB folder menu (prioritized by folder then natural name)
 * - Right pane: compact, responsive 4–7 column poster wall where focused items stay 100% visible
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun TvLibraryScreen(
    uiState: CinemaUiState,
    onSelectFolder: (String) -> Unit,
    onUpdateSearchQuery: (String) -> Unit,
    onClearSearchQuery: () -> Unit,
    onPlayMovie: (UsbMediaFile) -> Unit,
    onRescanUsb: () -> Unit,
    onOpenThemePicker: () -> Unit,
    onPickSafDrive: () -> Unit = {},
    onRequestPermission: () -> Unit = {},
    onRequestUsbRawAccess: () -> Unit = {},
    onOpenDiagnosticLog: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val sidebarFocusRequester = remember { FocusRequester() }
    val gridFocusRequester = remember { FocusRequester() }
    val searchBarFocusRequester = remember { FocusRequester() }
    val folderListState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    var isFocusInRightGrid by remember { mutableStateOf(false) }
    var hasRequestedInitialFocus by remember { mutableStateOf(false) }

    // Deterministically focus the exact currently selected directory in the left menu
    // Index 0 = "全部影视", Index 1 = divider (when folderGroups is non-empty), Index 2..N = folderGroups
    val returnFocusToSelectedFolder: () -> Unit = {
        val targetListIndex = when (uiState.selectedFolderKey) {
            CinemaUiState.ALL_MOVIES_KEY -> 0
            else -> {
                val folderIdx = uiState.folderGroups.indexOfFirst { it.folderKey == uiState.selectedFolderKey }
                if (folderIdx >= 0) folderIdx + 2 else 0
            }
        }
        val isVisible = folderListState.layoutInfo.visibleItemsInfo.any { it.index == targetListIndex }
        if (isVisible) {
            runCatching { sidebarFocusRequester.requestFocus() }
        } else {
            coroutineScope.launch {
                folderListState.scrollToItem(targetListIndex)
                runCatching { sidebarFocusRequester.requestFocus() }
            }
        }
    }

    // Ensure TV remote focus lands on the "全部影视" menu item immediately on launch (when no modal dialog is up)
    LaunchedEffect(uiState.resumePrompt) {
        if (uiState.resumePrompt == null && !hasRequestedInitialFocus) {
            hasRequestedInitialFocus = true
            runCatching { sidebarFocusRequester.requestFocus() }
        }
    }

    // When returning from playback or dismissing the resume dialog, ensure the matched folder in the left menu holds focus
    var wasResumePromptVisible by remember { mutableStateOf(false) }
    LaunchedEffect(uiState.resumePrompt, uiState.highlightedMovieUri) {
        if (uiState.resumePrompt != null) {
            wasResumePromptVisible = true
        } else if (wasResumePromptVisible) {
            wasResumePromptVisible = false
            kotlinx.coroutines.delay(60L)
            returnFocusToSelectedFolder()
        }
    }

    // Pressing TV remote Back while browsing the movie grid returns focus cleanly to the selected folder
    BackHandler(enabled = isFocusInRightGrid) {
        returnFocusToSelectedFolder()
    }

    Row(
        modifier = modifier
            .fillMaxSize()
            .background(CinemaCanvas)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .testTag("tv_library_screen"),
    ) {
        // Left Pane: Elevated USB Folder Menu (Up/Down strictly locked inside left menu)
        UsbFolderSidebar(
            uiState = uiState,
            folderListState = folderListState,
            activeItemFocusRequester = sidebarFocusRequester,
            rightGridFocusRequester = gridFocusRequester,
            rightSearchFocusRequester = searchBarFocusRequester,
            onSelectFolder = onSelectFolder,
            onRescanUsb = onRescanUsb,
            onOpenThemePicker = onOpenThemePicker,
            onOpenDiagnosticLog = onOpenDiagnosticLog,
        )

        VerticalDivider(
            thickness = 1.dp,
            color = CinemaDivider,
        )

        // Right Pane: Responsive Flat Movie Poster Grid with Top Search Bar
        MovieGridStage(
            uiState = uiState,
            isGridFocused = isFocusInRightGrid,
            sidebarFocusRequester = sidebarFocusRequester,
            gridFocusRequester = gridFocusRequester,
            searchBarFocusRequester = searchBarFocusRequester,
            onReturnToSelectedFolder = returnFocusToSelectedFolder,
            onUpdateSearchQuery = onUpdateSearchQuery,
            onClearSearchQuery = onClearSearchQuery,
            onPlayMovie = onPlayMovie,
            onRescanUsb = onRescanUsb,
            onPickSafDrive = onPickSafDrive,
            onRequestPermission = onRequestPermission,
            onRequestUsbRawAccess = onRequestUsbRawAccess,
            onOpenDiagnosticLog = onOpenDiagnosticLog,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .onFocusChanged { isFocusInRightGrid = it.hasFocus },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
private fun UsbFolderSidebar(
    uiState: CinemaUiState,
    folderListState: LazyListState,
    activeItemFocusRequester: FocusRequester,
    rightGridFocusRequester: FocusRequester,
    rightSearchFocusRequester: FocusRequester,
    onSelectFolder: (String) -> Unit,
    onRescanUsb: () -> Unit,
    onOpenThemePicker: () -> Unit,
    onOpenDiagnosticLog: () -> Unit = {},
) {
    val focusTargetKey = remember(uiState.folderGroups, uiState.selectedFolderKey) {
        when {
            uiState.selectedFolderKey == CinemaUiState.ALL_MOVIES_KEY -> CinemaUiState.ALL_MOVIES_KEY
            uiState.folderGroups.any { it.folderKey == uiState.selectedFolderKey } -> uiState.selectedFolderKey
            else -> CinemaUiState.ALL_MOVIES_KEY
        }
    }
    val hasRightContentToFocus = uiState.displayedMovies.isNotEmpty() ||
        (!uiState.scanProgress.isScanning && (uiState.searchQuery.isNotBlank() || uiState.connectedDrives.isNotEmpty()))

    Column(
        modifier = Modifier
            .width(244.dp)
            .fillMaxHeight()
            .background(CinemaSidebar)
            .focusProperties {
                // Entering the sidebar from the right ALWAYS lands on the currently selected directory
                enter = { activeItemFocusRequester }
                // Strictly prevent Up/Down/Left from ever escaping the left folder menu into the right grid
                exit = { direction ->
                    when (direction) {
                        FocusDirection.Up,
                        FocusDirection.Down,
                        FocusDirection.Left,
                        -> FocusRequester.Cancel
                        FocusDirection.Right -> {
                            if (hasRightContentToFocus) rightGridFocusRequester else rightSearchFocusRequester
                        }
                        else -> FocusRequester.Default
                    }
                }
            }
            .focusGroup()
            .testTag("usb_folder_sidebar"),
    ) {
        // Brand Header with new sculpted app emblem + Theme Switcher & USB Rescan buttons
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(62.dp)
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Image(
                painter = painterResource(id = R.drawable.u_vision_icon),
                contentDescription = stringResource(R.string.app_name),
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(32.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .border(1.dp, CinemaAccent.copy(alpha = 0.4f), RoundedCornerShape(8.dp)),
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(if (uiState.connectedDrives.isNotEmpty()) EmeraldUsb else CinemaAccent),
                    )
                    Text(
                        text = if (uiState.connectedDrives.isNotEmpty()) {
                            stringResource(R.string.usb_connected_badge, uiState.connectedDrives.size)
                        } else {
                            stringResource(R.string.usb_waiting_badge)
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            FlatCircleIconButton(
                icon = Icons.Rounded.Palette,
                contentDescription = stringResource(R.string.theme_switch_button),
                testTag = "sidebar_theme_button",
                onClick = onOpenThemePicker,
            )

            FlatCircleIconButton(
                icon = Icons.Rounded.Refresh,
                contentDescription = stringResource(R.string.usb_rescan_button),
                testTag = "sidebar_rescan_button",
                isLoading = uiState.scanProgress.isScanning,
                onClick = onRescanUsb,
            )
        }

        HorizontalDivider(thickness = 1.dp, color = CinemaDivider)

        // Folder Menu List with comfortable bring-into-view margin & auto-scroll to active folder
        LaunchedEffect(uiState.selectedFolderKey, uiState.folderGroups.size) {
            val targetIdx = when (uiState.selectedFolderKey) {
                CinemaUiState.ALL_MOVIES_KEY -> 0
                else -> {
                    val folderIdx = uiState.folderGroups.indexOfFirst { it.folderKey == uiState.selectedFolderKey }
                    if (folderIdx >= 0) folderIdx + 2 else -1
                }
            }
            if (targetIdx >= 0) {
                folderListState.animateScrollToItem(targetIdx)
            }
        }

        CompositionLocalProvider(LocalBringIntoViewSpec provides TvComfortBringIntoViewSpec) {
            LazyColumn(
                state = folderListState,
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("usb_folder_menu_list"),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                // "全部影视" is permanently pinned at the very top of the menu
                item(key = "folder_all") {
                    FolderMenuItem(
                        label = stringResource(R.string.folder_all_movies),
                        count = uiState.allMovies.size,
                        isAllItem = true,
                        selected = uiState.selectedFolderKey == CinemaUiState.ALL_MOVIES_KEY,
                        onActivate = { onSelectFolder(CinemaUiState.ALL_MOVIES_KEY) },
                        testTag = "folder_menu_all",
                        focusRequester = if (focusTargetKey == CinemaUiState.ALL_MOVIES_KEY) activeItemFocusRequester else null,
                    )
                }

                if (uiState.folderGroups.isNotEmpty()) {
                    item(key = "folder_all_divider") {
                        HorizontalDivider(
                            thickness = 1.dp,
                            color = CinemaDivider,
                            modifier = Modifier.padding(vertical = 4.dp, horizontal = 6.dp),
                        )
                    }
                }

                items(uiState.folderGroups, key = { it.folderKey }) { folder: FolderCategoryGroup ->
                    FolderMenuItem(
                        label = folder.folderName,
                        count = folder.videoCount,
                        isAllItem = false,
                        selected = uiState.selectedFolderKey == folder.folderKey,
                        onActivate = { onSelectFolder(folder.folderKey) },
                        testTag = "folder_menu_${folder.folderKey.hashCode()}",
                        focusRequester = if (focusTargetKey == folder.folderKey) activeItemFocusRequester else null,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FolderMenuItem(
    label: String,
    count: Int,
    isAllItem: Boolean,
    selected: Boolean,
    onActivate: () -> Unit,
    testTag: String,
    focusRequester: FocusRequester? = null,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val bringIntoViewRequester = remember { BringIntoViewRequester() }

    // Instant preview + keep focused folder 100% inside viewport as TV remote navigates up/down
    LaunchedEffect(isFocused) {
        if (isFocused) {
            onActivate()
            bringIntoViewRequester.bringIntoView()
        }
    }

    val scale by animateFloatAsState(
        targetValue = if (isFocused) 1.045f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.74f),
        label = "folder_item_scale",
    )
    val shadowElev by animateDpAsState(
        targetValue = if (isFocused) 6.dp else 0.dp,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "folder_item_elevation",
    )
    val bgColor by animateColorAsState(
        targetValue = when {
            isFocused -> CinemaAccentSoft
            selected -> CinemaSurfaceSoft
            else -> Color.Transparent
        },
        label = "folder_item_bg",
    )
    val borderColor by animateColorAsState(
        targetValue = if (isFocused) CinemaAccent else Color.Transparent,
        label = "folder_item_border",
    )
    val textColor by animateColorAsState(
        targetValue = when {
            selected || isFocused -> CinemaAccent
            else -> TextPrimary
        },
        label = "folder_item_text",
    )
    val iconTint by animateColorAsState(
        targetValue = when {
            selected || isFocused -> CinemaAccent
            else -> TextMuted
        },
        label = "folder_item_icon",
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .zIndex(if (isFocused) 2f else 0f)
            .bringIntoViewRequester(bringIntoViewRequester)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .scale(scale)
            .shadow(
                elevation = shadowElev,
                shape = RoundedCornerShape(10.dp),
                ambientColor = CinemaAccent.copy(alpha = 0.25f),
                spotColor = CinemaAccent.copy(alpha = 0.32f),
            )
            .testTag(testTag)
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(10.dp))
            .background(bgColor)
            .border(
                width = if (isFocused) 2.dp else 0.dp,
                color = borderColor,
                shape = RoundedCornerShape(10.dp),
            )
            .onKeyEvent { event ->
                val isOkKey = event.key == Key.DirectionCenter || event.key == Key.Enter || event.key == Key.NumPadEnter
                if (!isOkKey) return@onKeyEvent false
                when (event.type) {
                    KeyEventType.KeyDown -> true
                    KeyEventType.KeyUp -> {
                        onActivate()
                        true
                    }
                    else -> false
                }
            }
            .clickable(
                interactionSource = interactionSource,
                indication = androidx.compose.material3.ripple(color = CinemaAccent),
                onClick = onActivate,
            )
            .focusable(interactionSource = interactionSource)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            imageVector = if (isAllItem) Icons.Rounded.Movie else Icons.Rounded.Folder,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(18.dp),
        )

        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontWeight = if (selected || isFocused) FontWeight.Bold else FontWeight.Medium,
            ),
            color = textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )

        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(if (selected || isFocused) CinemaAccent.copy(alpha = 0.14f) else CinemaSurfaceSoft)
                .padding(horizontal = 7.dp, vertical = 2.dp),
        ) {
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.labelSmall,
                color = if (selected || isFocused) CinemaAccent else TextSecondary,
            )
        }
    }
}

@Composable
private fun FlatCircleIconButton(
    icon: ImageVector,
    contentDescription: String,
    testTag: String,
    onClick: () -> Unit,
    isLoading: Boolean = false,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isFocused) 1.12f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.72f),
        label = "circle_btn_scale",
    )
    val shadowElev by animateDpAsState(
        targetValue = if (isFocused) 6.dp else 0.dp,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "circle_btn_elevation",
    )

    Box(
        modifier = Modifier
            .zIndex(if (isFocused) 2f else 0f)
            .scale(scale)
            .shadow(
                elevation = shadowElev,
                shape = CircleShape,
                ambientColor = CinemaAccent.copy(alpha = 0.35f),
                spotColor = CinemaAccent.copy(alpha = 0.45f),
            )
            .testTag(testTag)
            .minimumInteractiveComponentSize()
            .size(34.dp)
            .clip(CircleShape)
            .background(if (isFocused) CinemaAccentSoft else CinemaSurfaceSoft)
            .border(
                width = if (isFocused) 2.dp else 1.dp,
                color = if (isFocused) CinemaAccent else CinemaDivider,
                shape = CircleShape,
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
                indication = androidx.compose.material3.ripple(color = CinemaAccent),
                onClick = onClick,
            )
            .focusable(interactionSource = interactionSource),
        contentAlignment = Alignment.Center,
    ) {
        if (isLoading) {
            CircularProgressIndicator(
                color = CinemaAccent,
                strokeWidth = 2.dp,
                modifier = Modifier.size(15.dp),
            )
        } else {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (isFocused) CinemaAccent else TextSecondary,
                modifier = Modifier.size(17.dp),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
private fun MovieGridStage(
    uiState: CinemaUiState,
    isGridFocused: Boolean,
    sidebarFocusRequester: FocusRequester,
    gridFocusRequester: FocusRequester,
    searchBarFocusRequester: FocusRequester,
    onReturnToSelectedFolder: () -> Unit,
    onUpdateSearchQuery: (String) -> Unit,
    onClearSearchQuery: () -> Unit,
    onPlayMovie: (UsbMediaFile) -> Unit,
    onRescanUsb: () -> Unit = {},
    onPickSafDrive: () -> Unit = {},
    onRequestPermission: () -> Unit = {},
    onRequestUsbRawAccess: () -> Unit = {},
    onOpenDiagnosticLog: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var focusedMovie by remember(uiState.selectedFolderKey, uiState.searchQuery) { mutableStateOf<UsbMediaFile?>(null) }
    val gridState = rememberLazyGridState()
    val coroutineScope = rememberCoroutineScope()
    val lastCardFocusRequester = remember { FocusRequester() }
    var isPosterAreaFocused by remember { mutableStateOf(false) }

    // Scroll cleanly to the last watched movie in this folder (if present), otherwise top of folder
    LaunchedEffect(uiState.selectedFolderKey, uiState.highlightedMovieUri, uiState.displayedMovies.size, uiState.searchQuery) {
        val highlightIdx = if (uiState.searchQuery.isBlank()) {
            uiState.highlightedMovieUri?.let { targetUri ->
                uiState.displayedMovies.indexOfFirst { it.uriString == targetUri }
            } ?: -1
        } else {
            -1
        }
        if (highlightIdx >= 0) {
            gridState.scrollToItem(highlightIdx)
        } else if (uiState.displayedMovies.isNotEmpty()) {
            gridState.scrollToItem(0)
        }
    }

    val activeFocusedMovie = if (isGridFocused && isPosterAreaFocused) focusedMovie else null
    val ambientTopTint = CinemaAccent.copy(alpha = 0.08f)
    val stageCanvas = CinemaCanvas

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colorStops = arrayOf(
                        0.0f to ambientTopTint,
                        0.28f to stageCanvas,
                        1.0f to stageCanvas,
                    ),
                ),
            ),
    ) {
        // Slim Airy Header Bar: shows folder title or focused movie details on the left, and TV remote Search Bar on the right
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(62.dp)
                .padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (activeFocusedMovie != null) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = activeFocusedMovie.displayTitle,
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (activeFocusedMovie.resolutionBadge.isNotBlank()) {
                        SpecBadge(
                            text = activeFocusedMovie.resolutionBadge,
                            accent = activeFocusedMovie.isUhd,
                            darkSurface = false,
                        )
                    }
                    val detailParts = buildList {
                        activeFocusedMovie.releaseYear?.let { add(it.toString()) }
                        if (activeFocusedMovie.durationMs > 0L) {
                            add(MediaFilenameParser.formatDuration(activeFocusedMovie.durationMs))
                        }
                        if (activeFocusedMovie.codecBadge.isNotBlank()) add(activeFocusedMovie.codecBadge)
                        add(activeFocusedMovie.folderName)
                    }
                    if (detailParts.isNotEmpty()) {
                        Text(
                            text = detailParts.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = uiState.selectedFolderTitle,
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${stringResource(R.string.folder_movie_count, uiState.displayedMovies.size)} · ${stringResource(R.string.sorted_by_name_hint)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        maxLines = 1,
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (uiState.scanProgress.isScanning) {
                    CircularProgressIndicator(
                        color = CinemaAccent,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(15.dp),
                    )
                    Text(
                        text = stringResource(R.string.usb_scanning_status),
                        style = MaterialTheme.typography.labelMedium,
                        color = CinemaAccent,
                    )
                }

                TvMovieSearchBar(
                    query = uiState.searchQuery,
                    hasResultsBelow = uiState.displayedMovies.isNotEmpty() ||
                        (!uiState.scanProgress.isScanning && (uiState.searchQuery.isNotBlank() || uiState.connectedDrives.isNotEmpty())),
                    searchInputFocusRequester = searchBarFocusRequester,
                    gridFocusRequester = gridFocusRequester,
                    onQueryChange = onUpdateSearchQuery,
                    onClearQuery = onClearSearchQuery,
                    onReturnToSelectedFolder = onReturnToSelectedFolder,
                )
            }
        }

        HorizontalDivider(thickness = 1.dp, color = CinemaDivider)

        if (uiState.displayedMovies.isEmpty() && uiState.scanProgress.isScanning) {
            // TV-focused skeleton poster grid while scanning USB / external drives so the screen never goes blank
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val horizontalPad = 22.dp
                val itemSpacing = 16.dp
                val availableWidth = (maxWidth - horizontalPad * 2).coerceAtLeast(240.dp)
                val maxCardWidthByHeight = ((maxHeight * 0.36f) * (16f / 9f)).coerceIn(144.dp, 200.dp)
                val targetCardWidth = minOf(152.dp, maxCardWidthByHeight)
                val columns = ((availableWidth + itemSpacing) / (targetCardWidth + itemSpacing))
                    .toInt()
                    .coerceIn(3, 5)

                TvPosterSkeletonGrid(
                    columns = columns,
                    horizontalPad = horizontalPad,
                    itemSpacing = itemSpacing,
                )
            }
        } else if (uiState.displayedMovies.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp)
                    .testTag("empty_usb_library_state"),
                contentAlignment = Alignment.Center,
            ) {
                if (uiState.searchQuery.isNotBlank()) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(64.dp)
                                .clip(CircleShape)
                                .background(CinemaAccentSoft),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = null,
                                tint = CinemaAccent,
                                modifier = Modifier.size(32.dp),
                            )
                        }
                        Text(
                            text = stringResource(R.string.search_no_results_title),
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            color = TextPrimary,
                        )
                        Text(
                            text = stringResource(
                                R.string.search_no_results_subtitle,
                                uiState.selectedFolderTitle,
                                uiState.searchQuery.trim(),
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary,
                        )
                        TvActionButton(
                            text = stringResource(R.string.search_clear_button),
                            onClick = {
                                onClearSearchQuery()
                                runCatching { searchBarFocusRequester.requestFocus() }
                            },
                            icon = Icons.Rounded.Close,
                            primary = false,
                            darkSurface = false,
                            testTag = "empty_search_clear_button",
                            modifier = Modifier
                                .focusRequester(gridFocusRequester)
                                .onPreviewKeyEvent { event ->
                                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                    when (event.key) {
                                        Key.DirectionLeft -> {
                                            onReturnToSelectedFolder()
                                            true
                                        }
                                        Key.DirectionUp -> {
                                            runCatching { searchBarFocusRequester.requestFocus() }
                                            true
                                        }
                                        else -> false
                                    }
                                },
                        )
                    }
                } else {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(64.dp)
                                .clip(CircleShape)
                                .background(CinemaAccentSoft),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Usb,
                                contentDescription = null,
                                tint = CinemaAccent,
                                modifier = Modifier.size(32.dp),
                            )
                        }
                        Text(
                            text = when {
                                uiState.scanProgress.isScanning -> "正在扫描 U 盘…"
                                uiState.connectedDrives.isEmpty() -> stringResource(R.string.usb_waiting_title)
                                else -> "暂无视频"
                            },
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            color = TextPrimary,
                        )
                        Text(
                            text = when {
                                uiState.connectedDrives.isEmpty() -> stringResource(R.string.usb_waiting_subtitle)
                                Build.VERSION.SDK_INT >= Build.VERSION_CODES.R ->
                                    "支持 FAT32 / exFAT / NTFS 自动直读，如未弹出授权请点下方按钮"
                                else -> "支持 MP4 / MKV / AVI / MOV / TS"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary,
                        )
                        if (!uiState.scanProgress.isScanning && uiState.connectedDrives.isNotEmpty()) {
                            Text(
                                text = "已识别：${uiState.connectedDrives.joinToString(" / ") { it.label }}",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextMuted,
                            )
                            val emptyActionUpHandler: (Boolean) -> Modifier = { isLeftmost ->
                                Modifier
                                    .then(if (isLeftmost) Modifier.focusRequester(gridFocusRequester) else Modifier)
                                    .onPreviewKeyEvent { event ->
                                        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                        when (event.key) {
                                            Key.DirectionUp -> {
                                                runCatching { searchBarFocusRequester.requestFocus() }
                                                true
                                            }
                                            Key.DirectionLeft -> {
                                                if (isLeftmost) {
                                                    onReturnToSelectedFolder()
                                                    true
                                                } else {
                                                    false
                                                }
                                            }
                                            else -> false
                                        }
                                    }
                            }
                            Row(
                                modifier = Modifier.padding(top = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                TvActionButton(
                                    text = "USB 直读扫描",
                                    onClick = onRequestUsbRawAccess,
                                    icon = Icons.Rounded.Usb,
                                    primary = true,
                                    darkSurface = false,
                                    testTag = "empty_usb_raw_button",
                                    modifier = emptyActionUpHandler(true),
                                )
                                TvActionButton(
                                    text = "重新扫描",
                                    onClick = onRescanUsb,
                                    icon = Icons.Rounded.Refresh,
                                    primary = false,
                                    darkSurface = false,
                                    testTag = "empty_rescan_button",
                                    modifier = emptyActionUpHandler(false),
                                )
                                TvActionButton(
                                    text = "手动选目录",
                                    onClick = onPickSafDrive,
                                    icon = Icons.Rounded.Folder,
                                    primary = false,
                                    darkSurface = false,
                                    testTag = "empty_pick_saf_button",
                                    modifier = emptyActionUpHandler(false),
                                )
                                TvActionButton(
                                    text = "查看日志",
                                    onClick = onOpenDiagnosticLog,
                                    icon = Icons.Rounded.BugReport,
                                    primary = false,
                                    darkSurface = false,
                                    testTag = "empty_log_button",
                                    modifier = emptyActionUpHandler(false),
                                )
                            }
                        }
                    }
                }
            }
        } else {
            // Responsive Compact Poster Grid: dynamically adapts column count to width AND height
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .onFocusChanged { isPosterAreaFocused = it.hasFocus },
            ) {
                val horizontalPad = 22.dp
                val itemSpacing = 16.dp
                val availableWidth = (maxWidth - horizontalPad * 2).coerceAtLeast(240.dp)
                // Keep each 16:9 landscape card compact so 4 columns fit cleanly across standard TV widths
                val maxCardWidthByHeight = ((maxHeight * 0.36f) * (16f / 9f)).coerceIn(144.dp, 200.dp)
                val targetCardWidth = minOf(152.dp, maxCardWidthByHeight)
                val columns = ((availableWidth + itemSpacing) / (targetCardWidth + itemSpacing))
                    .toInt()
                    .coerceIn(3, 5)
                val movies = uiState.displayedMovies
                val totalCount = movies.size
                val lastRowStart = if (totalCount > 0) ((totalCount - 1) / columns) * columns else 0

                CompositionLocalProvider(LocalBringIntoViewSpec provides TvComfortBringIntoViewSpec) {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(columns),
                        state = gridState,
                        modifier = Modifier
                            .fillMaxSize()
                            .focusRequester(gridFocusRequester)
                            .focusProperties {
                                // Up from the top row enters the search bar above the poster wall; Left returns to active folder
                                exit = { direction ->
                                    when (direction) {
                                        FocusDirection.Up -> searchBarFocusRequester
                                        FocusDirection.Down,
                                        FocusDirection.Right,
                                        -> FocusRequester.Cancel
                                        FocusDirection.Left -> sidebarFocusRequester
                                        else -> FocusRequester.Default
                                    }
                                }
                            }
                            .focusGroup()
                            .testTag("movie_poster_grid"),
                        contentPadding = PaddingValues(
                            start = horizontalPad,
                            end = horizontalPad,
                            top = 16.dp,
                            bottom = 32.dp,
                        ),
                        horizontalArrangement = Arrangement.spacedBy(itemSpacing),
                        verticalArrangement = Arrangement.spacedBy(18.dp),
                    ) {
                        items(
                            count = totalCount,
                            key = { index -> movies[index].uriString },
                        ) { index ->
                            val movie = movies[index]
                            val isLeftmostColumn = index % columns == 0
                            val isTopRow = index < columns
                            val isLastItem = index == totalCount - 1
                            val isUnevenSecondLastRow = index < lastRowStart && index + columns >= totalCount

                            FlatMoviePosterCard(
                                movie = movie,
                                onClick = { onPlayMovie(movie) },
                                onFocused = { focusedMovie = movie },
                                modifier = Modifier
                                    .then(if (isLastItem) Modifier.focusRequester(lastCardFocusRequester) else Modifier)
                                    .then(
                                        if (isLeftmostColumn) {
                                            Modifier.focusProperties {
                                                left = sidebarFocusRequester
                                            }
                                        } else {
                                            Modifier
                                        },
                                    )
                                    .onPreviewKeyEvent { event ->
                                        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                        when {
                                            // Pressing Up on the top row of the poster wall jumps cleanly to the Search Bar above
                                            isTopRow && event.key == Key.DirectionUp -> {
                                                runCatching { searchBarFocusRequester.requestFocus() }
                                                true
                                            }
                                            // Pressing Left on the leftmost column deterministically lands on the currently selected folder
                                            isLeftmostColumn && event.key == Key.DirectionLeft -> {
                                                onReturnToSelectedFolder()
                                                true
                                            }
                                            // Pressing Down on an uneven second-to-last row moves smoothly to the last item
                                            isUnevenSecondLastRow && event.key == Key.DirectionDown -> {
                                                coroutineScope.launch {
                                                    gridState.animateScrollToItem(totalCount - 1)
                                                    runCatching { lastCardFocusRequester.requestFocus() }
                                                }
                                                true
                                            }
                                            else -> false
                                        }
                                    },
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun TvMovieSearchBar(
    query: String,
    hasResultsBelow: Boolean,
    searchInputFocusRequester: FocusRequester,
    gridFocusRequester: FocusRequester,
    onQueryChange: (String) -> Unit,
    onClearQuery: () -> Unit,
    onReturnToSelectedFolder: () -> Unit,
) {
    val keyboardController = LocalSoftwareKeyboardController.current
    val clearButtonFocusRequester = remember { FocusRequester() }
    var isInputFocused by remember { mutableStateOf(false) }

    val inputScale by animateFloatAsState(
        targetValue = if (isInputFocused) 1.045f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.75f),
        label = "search_bar_scale",
    )
    val inputElevation by animateDpAsState(
        targetValue = if (isInputFocused) 7.dp else 0.dp,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "search_bar_elevation",
    )
    val bgColor by animateColorAsState(
        targetValue = if (isInputFocused) CinemaSidebar else CinemaSurfaceSoft,
        label = "search_bar_bg",
    )
    val borderColor by animateColorAsState(
        targetValue = if (isInputFocused) CinemaAccent else CinemaDivider,
        label = "search_bar_border",
    )

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        BasicTextField(
            value = query,
            onValueChange = onQueryChange,
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyMedium.copy(
                color = TextPrimary,
                fontWeight = FontWeight.Medium,
            ),
            cursorBrush = SolidColor(CinemaAccent),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(
                onSearch = {
                    keyboardController?.hide()
                    if (hasResultsBelow) {
                        runCatching { gridFocusRequester.requestFocus() }
                    }
                },
            ),
            modifier = Modifier
                .width(248.dp)
                .height(38.dp)
                .zIndex(if (isInputFocused) 3f else 0f)
                .focusRequester(searchInputFocusRequester)
                .onFocusChanged { isInputFocused = it.isFocused }
                .scale(inputScale)
                .shadow(
                    elevation = inputElevation,
                    shape = RoundedCornerShape(999.dp),
                    ambientColor = CinemaAccent.copy(alpha = 0.25f),
                    spotColor = CinemaAccent.copy(alpha = 0.35f),
                )
                .clip(RoundedCornerShape(999.dp))
                .background(bgColor)
                .border(
                    width = if (isInputFocused) 2.dp else 1.dp,
                    color = borderColor,
                    shape = RoundedCornerShape(999.dp),
                )
                .focusProperties {
                    up = FocusRequester.Cancel
                    down = if (hasResultsBelow) gridFocusRequester else FocusRequester.Cancel
                    right = if (query.isNotEmpty()) clearButtonFocusRequester else FocusRequester.Cancel
                }
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (event.key) {
                        Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                            keyboardController?.show()
                            false
                        }
                        Key.DirectionDown -> {
                            keyboardController?.hide()
                            if (hasResultsBelow) {
                                runCatching { gridFocusRequester.requestFocus() }
                            }
                            true
                        }
                        Key.DirectionLeft -> {
                            if (query.isEmpty()) {
                                keyboardController?.hide()
                                onReturnToSelectedFolder()
                                true
                            } else {
                                false
                            }
                        }
                        Key.DirectionRight -> {
                            if (query.isNotEmpty()) {
                                runCatching { clearButtonFocusRequester.requestFocus() }
                                true
                            } else {
                                true
                            }
                        }
                        else -> false
                    }
                }
                .testTag("movie_search_bar_input"),
            decorationBox = { innerTextField ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = if (isInputFocused || query.isNotEmpty()) CinemaAccent else TextMuted,
                        modifier = Modifier.size(17.dp),
                    )
                    Box(
                        modifier = Modifier.weight(1f),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (query.isEmpty()) {
                            Text(
                                text = stringResource(R.string.search_bar_placeholder),
                                style = MaterialTheme.typography.bodySmall,
                                color = TextMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        innerTextField()
                    }
                }
            },
        )

        if (query.isNotEmpty()) {
            val clearInteractionSource = remember { MutableInteractionSource() }
            val isClearFocused by clearInteractionSource.collectIsFocusedAsState()
            val clearScale by animateFloatAsState(
                targetValue = if (isClearFocused) 1.12f else 1f,
                animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.72f),
                label = "search_clear_scale",
            )
            val clearElev by animateDpAsState(
                targetValue = if (isClearFocused) 6.dp else 0.dp,
                animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                label = "search_clear_elevation",
            )

            Box(
                modifier = Modifier
                    .zIndex(if (isClearFocused) 3f else 0f)
                    .focusRequester(clearButtonFocusRequester)
                    .scale(clearScale)
                    .shadow(elevation = clearElev, shape = CircleShape)
                    .testTag("movie_search_clear_button")
                    .minimumInteractiveComponentSize()
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(if (isClearFocused) CinemaAccentSoft else CinemaSurfaceSoft)
                    .border(
                        width = if (isClearFocused) 2.dp else 1.dp,
                        color = if (isClearFocused) CinemaAccent else CinemaDivider,
                        shape = CircleShape,
                    )
                    .onPreviewKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        when (event.key) {
                            Key.DirectionLeft -> {
                                runCatching { searchInputFocusRequester.requestFocus() }
                                true
                            }
                            Key.DirectionDown -> {
                                if (hasResultsBelow) {
                                    runCatching { gridFocusRequester.requestFocus() }
                                }
                                true
                            }
                            Key.DirectionUp, Key.DirectionRight -> true
                            Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                                onClearQuery()
                                runCatching { searchInputFocusRequester.requestFocus() }
                                true
                            }
                            else -> false
                        }
                    }
                    .clickable(
                        interactionSource = clearInteractionSource,
                        indication = androidx.compose.material3.ripple(color = CinemaAccent),
                        onClick = {
                            onClearQuery()
                            runCatching { searchInputFocusRequester.requestFocus() }
                        },
                    )
                    .focusable(interactionSource = clearInteractionSource),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.search_clear_button),
                    tint = if (isClearFocused) CinemaAccent else TextSecondary,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}
