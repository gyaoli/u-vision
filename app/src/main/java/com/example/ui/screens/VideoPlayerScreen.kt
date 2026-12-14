package com.example.ui.screens

import android.app.Activity
import android.content.Context
import android.net.Uri
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.example.R
import com.example.data.model.AspectResizeMode
import com.example.data.model.PlayerPicturePreset
import com.example.data.model.UsbMediaFile
import com.example.data.sample.SampleUsbMediaData
import com.example.data.usb.MediaFilenameParser
import com.example.data.usb.UsbRawDataSourceFactory
import com.example.data.usb.UsbRawHostManager
import com.example.ui.ActivePlaybackSession
import com.example.ui.components.MoviePosterArtwork
import com.example.ui.components.SpecBadge
import com.example.ui.components.TvActionButton
import com.example.ui.components.TvFocusableSurface
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.PlayerAccent
import com.example.ui.theme.PlayerBackdrop
import com.example.ui.theme.PlayerBorder
import com.example.ui.theme.PlayerSurface
import com.example.ui.theme.PlayerTextPrimary
import com.example.ui.theme.PlayerTextSecondary
import kotlinx.coroutines.delay

@OptIn(UnstableApi::class)
@Composable
fun VideoPlayerScreen(
    session: ActivePlaybackSession,
    picturePreset: PlayerPicturePreset = PlayerPicturePreset.ORIGINAL,
    onSelectPicturePreset: (PlayerPicturePreset) -> Unit = {},
    onSwitchMovie: (UsbMediaFile, Boolean) -> Unit,
    onSaveProgress: (movie: UsbMediaFile, positionMs: Long, durationMs: Long) -> Unit,
    onClose: (movie: UsbMediaFile, positionMs: Long, durationMs: Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val movie = session.currentMovie
    val isDemoPreview = movie.uriString.startsWith(SampleUsbMediaData.DEMO_URI_PREFIX)
    val currentIndex = remember(session) {
        session.playlist.indexOfFirst { it.uriString == movie.uriString }.coerceAtLeast(0)
    }
    val hasPrev = currentIndex > 0
    val hasNext = currentIndex < session.playlist.lastIndex

    val resumeStartPositionMs = remember(movie.uriString, session.startFromBeginning, movie.lastPositionMs, movie.durationMs) {
        if (!session.startFromBeginning && movie.hasResumePoint) movie.lastPositionMs else 0L
    }
    var pendingResumeSeekMs by remember(movie.uriString, session.startFromBeginning) {
        mutableLongStateOf(resumeStartPositionMs)
    }
    var isPlaying by remember { mutableStateOf(true) }
    var isBuffering by remember { mutableStateOf(!isDemoPreview) }
    var playbackError by remember { mutableStateOf<String?>(null) }
    var currentPositionMs by remember(movie.uriString, session.startFromBeginning) {
        mutableLongStateOf(resumeStartPositionMs)
    }
    var totalDurationMs by remember(movie.uriString) {
        mutableLongStateOf(movie.durationMs.coerceAtLeast(1_000L))
    }
    var isSeekingManually by remember { mutableStateOf(false) }
    var sliderDragPositionMs by remember { mutableFloatStateOf(0f) }

    var showControls by remember { mutableStateOf(false) }
    var hudInteractionTick by remember { mutableIntStateOf(0) }
    var suppressNextOkKeyUp by remember { mutableStateOf(false) }
    var seekFeedbackText by remember { mutableStateOf<String?>(null) }
    var seekFeedbackDurationMs by remember { mutableLongStateOf(1_400L) }
    var seekFeedbackTick by remember { mutableIntStateOf(0) }
    var pendingSeekTargetMs by remember(movie.uriString) { mutableStateOf<Long?>(null) }
    var accumulatedSeekDeltaMs by remember(movie.uriString) { mutableLongStateOf(0L) }
    var seekCommitTick by remember(movie.uriString) { mutableIntStateOf(0) }
    var hasAutoAdvancedForMovie by remember(movie.uriString) { mutableStateOf(false) }
    var skipDisposeProgressSave by remember(movie.uriString) { mutableStateOf(false) }

    val playlistKey = remember(session.playlist) {
        session.playlist.joinToString("|") { it.uriString }
    }
    var loadedPlaylistKey by remember { mutableStateOf<String?>(null) }

    val pictureOverlayColor by animateColorAsState(
        targetValue = Color(picturePreset.overlayArgb),
        label = "player_picture_overlay",
    )

    val speedOptions = remember { listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f) }
    var speedIndex by remember { mutableIntStateOf(1) }
    var aspectMode by remember { mutableStateOf(AspectResizeMode.FIT) }

    val rootFocusRequester = remember { FocusRequester() }
    val playPauseFocusRequester = remember { FocusRequester() }

    val exoPlayer = remember(context) {
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(15_000, 30_000, 500, 1_000)
            .build()
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(UsbRawDataSourceFactory(context)))
            .setLoadControl(loadControl)
            .build()
            .apply {
                playWhenReady = true
            }
    }

    fun buildMediaItem(item: UsbMediaFile): MediaItem {
        val builder = MediaItem.Builder()
            .setMediaId(item.uriString)
            .setUri(Uri.parse(item.uriString))
        if (!item.sidecarSubtitleUri.isNullOrBlank()) {
            val subUri = Uri.parse(item.sidecarSubtitleUri)
            val subMime = when {
                item.sidecarSubtitleUri.endsWith(".vtt", ignoreCase = true) -> MimeTypes.TEXT_VTT
                item.sidecarSubtitleUri.endsWith(".ass", ignoreCase = true) ||
                    item.sidecarSubtitleUri.endsWith(".ssa", ignoreCase = true) -> MimeTypes.TEXT_SSA
                else -> MimeTypes.APPLICATION_SUBRIP
            }
            val subConfig = MediaItem.SubtitleConfiguration.Builder(subUri)
                .setMimeType(subMime)
                .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                .build()
            builder.setSubtitleConfigurations(listOf(subConfig))
        }
        return builder.build()
    }

    fun bumpHud() {
        showControls = true
        hudInteractionTick++
    }

    fun livePositionMs(): Long {
        if (isDemoPreview) return currentPositionMs
        val exoPos = exoPlayer.currentPosition.coerceAtLeast(0L)
        // If user exits before ExoPlayer finishes initial buffering/seeking, preserve the pending resume position
        return if (pendingResumeSeekMs > 0L && exoPos < 1_000L) pendingResumeSeekMs else exoPos
    }

    fun liveDurationMs(): Long =
        if (isDemoPreview) totalDurationMs else (exoPlayer.duration.takeIf { it > 0L } ?: totalDurationMs)

    fun persistProgressNow() {
        val pos = livePositionMs()
        if (pos >= 3_000L) {
            onSaveProgress(movie, pos, liveDurationMs())
        }
    }

    fun showTransientFeedback(message: String, durationMs: Long = 1_400L) {
        seekFeedbackText = message
        seekFeedbackDurationMs = durationMs
        seekFeedbackTick++
    }

    fun restartFromBeginning() {
        hasAutoAdvancedForMovie = false
        pendingResumeSeekMs = 0L
        if (!isDemoPreview) {
            exoPlayer.seekTo(0L)
            exoPlayer.playWhenReady = true
        }
        currentPositionMs = 0L
        isPlaying = true
        onSaveProgress(movie, 0L, liveDurationMs())
        showTransientFeedback("已从头播放", durationMs = 1_800L)
        bumpHud()
    }

    fun accumulateSeek(deltaMs: Long) {
        pendingResumeSeekMs = 0L
        val duration = liveDurationMs().coerceAtLeast(0L)
        val basePos = pendingSeekTargetMs ?: livePositionMs()
        val target = (basePos + deltaMs).coerceIn(0L, duration)
        accumulatedSeekDeltaMs = if (pendingSeekTargetMs != null) {
            accumulatedSeekDeltaMs + deltaMs
        } else {
            deltaMs
        }
        pendingSeekTargetMs = target
        currentPositionMs = target
        seekCommitTick++
        val seconds = accumulatedSeekDeltaMs / 1000L
        val sign = if (seconds >= 0L) "+" else ""
        showTransientFeedback(
            message = if (seconds >= 0L) "快进 ${sign}${seconds} 秒" else "后退 ${seconds} 秒",
            durationMs = 1_400L,
        )
    }

    fun switchToPreviousEpisode() {
        if (hasPrev) {
            val prevMovie = session.playlist[currentIndex - 1]
            skipDisposeProgressSave = true
            onSaveProgress(movie, livePositionMs(), liveDurationMs())
            showControls = false
            showTransientFeedback("上一集：${prevMovie.displayTitle}", durationMs = 2_000L)
            onSwitchMovie(prevMovie, true)
        } else {
            showTransientFeedback("已经是第一集", durationMs = 1_400L)
        }
    }

    fun switchToNextEpisode() {
        if (hasNext) {
            val nextMovie = session.playlist[currentIndex + 1]
            skipDisposeProgressSave = true
            onSaveProgress(movie, livePositionMs(), liveDurationMs())
            showControls = false
            showTransientFeedback("下一集：${nextMovie.displayTitle}", durationMs = 2_000L)
            onSwitchMovie(nextMovie, true)
        } else {
            showTransientFeedback("已经是最后一集", durationMs = 1_400L)
        }
    }

    fun togglePlayPause() {
        if (isDemoPreview) {
            isPlaying = !isPlaying
            if (!isPlaying) {
                persistProgressNow()
                bumpHud()
            } else {
                showControls = false
            }
        } else {
            if (exoPlayer.isPlaying) {
                exoPlayer.pause()
                persistProgressNow()
                bumpHud()
            } else {
                if (exoPlayer.playbackState == Player.STATE_ENDED) {
                    hasAutoAdvancedForMovie = false
                    exoPlayer.seekTo(0L)
                }
                exoPlayer.play()
                showControls = false
            }
        }
    }

    fun exitPlayer() {
        onClose(movie, livePositionMs(), liveDurationMs())
    }

    fun handleAutoTransitionToMediaId(targetMediaId: String) {
        if (targetMediaId == movie.uriString || hasAutoAdvancedForMovie) return
        val nextMovie = session.playlist.firstOrNull { it.uriString == targetMediaId } ?: return
        hasAutoAdvancedForMovie = true
        skipDisposeProgressSave = true
        val dur = totalDurationMs.takeIf { it > 0L } ?: movie.durationMs
        if (dur > 0L) {
            onSaveProgress(movie, dur, dur)
        }
        showTransientFeedback("正在播放下一集：${nextMovie.displayTitle}", durationMs = 2_200L)
        onSwitchMovie(nextMovie, true)
    }

    fun handleVideoEnded() {
        if (hasAutoAdvancedForMovie) return
        hasAutoAdvancedForMovie = true
        val dur = liveDurationMs()
        if (dur > 0L) {
            onSaveProgress(movie, dur, dur)
        }
        if (hasNext) {
            skipDisposeProgressSave = true
            val nextIndex = currentIndex + 1
            val nextMovie = session.playlist[nextIndex]
            if (!isDemoPreview && loadedPlaylistKey == playlistKey && nextIndex in 0 until exoPlayer.mediaItemCount) {
                exoPlayer.seekTo(nextIndex, 0L)
                exoPlayer.playWhenReady = true
                if (exoPlayer.playbackState == Player.STATE_IDLE || exoPlayer.playbackState == Player.STATE_ENDED) {
                    exoPlayer.prepare()
                }
            }
            showTransientFeedback("正在播放下一集：${nextMovie.displayTitle}", durationMs = 2_200L)
            onSwitchMovie(nextMovie, true)
        } else {
            showControls = true
        }
    }

    val latestHandleAutoTransition by rememberUpdatedState(::handleAutoTransitionToMediaId)
    val latestHandleVideoEnded by rememberUpdatedState(::handleVideoEnded)

    BackHandler(onBack = { exitPlayer() })

    // Immediately save exact playback memory when TV powers off, sleeps, or user exits via Home key
    DisposableEffect(lifecycleOwner, movie.uriString, isDemoPreview) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                persistProgressNow()
                if (event == Lifecycle.Event.ON_STOP && !isDemoPreview && exoPlayer.isPlaying) {
                    exoPlayer.pause()
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    DisposableEffect(Unit) {
        UsbRawHostManager.isPlayerActive = true
        onDispose {
            UsbRawHostManager.isPlayerActive = false
        }
    }

    DisposableEffect(context) {
        val window = (context as? Activity)?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    // Prepare real ExoPlayer with full playlist for gapless auto-next & auto-resume
    LaunchedEffect(playlistKey, movie.uriString, session.startFromBeginning, isDemoPreview) {
        playbackError = null
        val targetStartMs = resumeStartPositionMs
        pendingResumeSeekMs = targetStartMs

        if (isDemoPreview) {
            exoPlayer.stop()
            loadedPlaylistKey = null
            isBuffering = false
            isPlaying = true
            totalDurationMs = movie.durationMs.coerceAtLeast(60_000L)
            currentPositionMs = targetStartMs
            pendingResumeSeekMs = 0L
            if (targetStartMs >= 3_000L) {
                showTransientFeedback(
                    "从 ${MediaFilenameParser.formatDuration(targetStartMs)} 继续",
                    durationMs = 2_600L,
                )
            } else {
                showTransientFeedback("正在播放：${movie.displayTitle}", durationMs = 2_000L)
            }
            return@LaunchedEffect
        }

        // If ExoPlayer already auto-transitioned natively to this episode, keep it playing without re-preparing
        if (loadedPlaylistKey == playlistKey &&
            exoPlayer.currentMediaItem?.mediaId == movie.uriString &&
            exoPlayer.playbackState != Player.STATE_IDLE &&
            exoPlayer.playbackState != Player.STATE_ENDED
        ) {
            isBuffering = exoPlayer.playbackState == Player.STATE_BUFFERING
            isPlaying = exoPlayer.isPlaying || exoPlayer.playWhenReady
            pendingResumeSeekMs = 0L
            currentPositionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            if (exoPlayer.duration > 0L) {
                totalDurationMs = exoPlayer.duration
            }
            exoPlayer.playbackParameters = PlaybackParameters(speedOptions[speedIndex])
            return@LaunchedEffect
        }

        val startPos = if (targetStartMs >= 3_000L) targetStartMs else 0L
        isBuffering = true
        currentPositionMs = startPos

        if (loadedPlaylistKey == playlistKey &&
            currentIndex in 0 until exoPlayer.mediaItemCount &&
            exoPlayer.getMediaItemAt(currentIndex).mediaId == movie.uriString
        ) {
            exoPlayer.seekTo(currentIndex, startPos)
            exoPlayer.playbackParameters = PlaybackParameters(speedOptions[speedIndex])
            exoPlayer.playWhenReady = true
            if (exoPlayer.playbackState == Player.STATE_IDLE || exoPlayer.playbackState == Player.STATE_ENDED) {
                exoPlayer.prepare()
            }
            if (startPos < 3_000L) {
                showTransientFeedback("正在播放：${movie.displayTitle}", durationMs = 2_000L)
            }
            return@LaunchedEffect
        }

        loadedPlaylistKey = playlistKey
        val items = session.playlist.map(::buildMediaItem)
        exoPlayer.setMediaItems(items, currentIndex, startPos)
        exoPlayer.playbackParameters = PlaybackParameters(speedOptions[speedIndex])
        exoPlayer.playWhenReady = true
        exoPlayer.prepare()
        if (startPos < 3_000L) {
            showTransientFeedback("正在播放：${movie.displayTitle}", durationMs = 2_000L)
        }
    }

    DisposableEffect(exoPlayer, movie.uriString, isDemoPreview) {
        val listener = object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (!isDemoPreview && reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                    mediaItem?.mediaId?.let { latestHandleAutoTransition(it) }
                }
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                if (!isDemoPreview) isPlaying = playing
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (!isDemoPreview) {
                    isBuffering = playbackState == Player.STATE_BUFFERING
                    val realDuration = exoPlayer.duration
                    if (realDuration > 0L) {
                        totalDurationMs = realDuration
                    }
                    // Verify and enforce exact resume position once container metadata & duration are ready
                    if (playbackState == Player.STATE_READY && pendingResumeSeekMs >= 3_000L) {
                        val target = pendingResumeSeekMs
                        pendingResumeSeekMs = 0L
                        val alreadyFinished = realDuration > 0L && target >= (realDuration * 0.97).toLong()
                        if (alreadyFinished) {
                            exoPlayer.seekTo(0L)
                            currentPositionMs = 0L
                        } else {
                            val clampedTarget = if (realDuration > 2_000L) {
                                target.coerceAtMost(realDuration - 1_500L)
                            } else {
                                target
                            }
                            if (kotlin.math.abs(exoPlayer.currentPosition - clampedTarget) > 2_000L) {
                                exoPlayer.seekTo(clampedTarget)
                            }
                            currentPositionMs = clampedTarget
                            showTransientFeedback(
                                "从 ${MediaFilenameParser.formatDuration(clampedTarget)} 继续",
                                durationMs = 2_600L,
                            )
                        }
                    }
                    if (playbackState == Player.STATE_ENDED) {
                        latestHandleVideoEnded()
                    }
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (!isDemoPreview) {
                    if (hasNext && totalDurationMs >= 10_000L && currentPositionMs >= totalDurationMs - 4_000L) {
                        latestHandleVideoEnded()
                        return
                    }
                    isBuffering = false
                    playbackError = error.localizedMessage ?: "解码失败"
                    showControls = true
                }
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            if (!skipDisposeProgressSave) {
                val savedPos = livePositionMs()
                if (savedPos >= 3_000L) {
                    onSaveProgress(movie, savedPos, liveDurationMs())
                }
            }
            exoPlayer.removeListener(listener)
        }
    }

    DisposableEffect(exoPlayer) {
        onDispose {
            exoPlayer.release()
        }
    }

    // Playback progress ticker + near-EOF hardware-decoder stall watchdog
    LaunchedEffect(exoPlayer, movie.uriString, isDemoPreview, isPlaying, speedIndex) {
        var tickCount = 0
        var lastExoPos = -1L
        var nearEndStallTicks = 0
        while (true) {
            if (!isSeekingManually && pendingSeekTargetMs == null) {
                if (isDemoPreview) {
                    if (isPlaying) {
                        val delta = (400L * speedOptions[speedIndex]).toLong()
                        currentPositionMs = (currentPositionMs + delta).coerceAtMost(totalDurationMs)
                        if (currentPositionMs >= totalDurationMs) {
                            isPlaying = false
                            latestHandleVideoEnded()
                        }
                    }
                } else if (pendingResumeSeekMs == 0L) {
                    val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
                    currentPositionMs = pos
                    if (exoPlayer.duration > 0L) {
                        totalDurationMs = exoPlayer.duration
                    }
                    if (playbackError == null) {
                        if (exoPlayer.playbackState == Player.STATE_ENDED) {
                            latestHandleVideoEnded()
                        } else if (exoPlayer.playWhenReady && totalDurationMs >= 10_000L && pos >= totalDurationMs - 1_200L) {
                            if (pos == lastExoPos || exoPlayer.playbackState == Player.STATE_BUFFERING) {
                                nearEndStallTicks++
                                if (nearEndStallTicks >= 3) {
                                    nearEndStallTicks = 0
                                    latestHandleVideoEnded()
                                }
                            } else {
                                nearEndStallTicks = 0
                            }
                        } else {
                            nearEndStallTicks = 0
                        }
                    }
                    lastExoPos = pos
                }
            }
            tickCount++
            // Autosave every ~3.2s so even sudden TV power loss preserves exact resume position
            if (tickCount % 8 == 0 && pendingResumeSeekMs == 0L && currentPositionMs >= 3_000L) {
                onSaveProgress(movie, currentPositionMs, liveDurationMs())
            }
            delay(400L)
        }
    }

    LaunchedEffect(showControls, isPlaying, hudInteractionTick) {
        if (showControls && isPlaying && playbackError == null) {
            delay(5_000L)
            showControls = false
        }
    }

    LaunchedEffect(movie.uriString, seekCommitTick) {
        if (pendingSeekTargetMs != null) {
            delay(260L)
            val target = pendingSeekTargetMs ?: return@LaunchedEffect
            if (!isDemoPreview) {
                exoPlayer.seekTo(target)
            }
            currentPositionMs = target
            pendingSeekTargetMs = null
            accumulatedSeekDeltaMs = 0L
            onSaveProgress(movie, target, liveDurationMs())
        }
    }

    LaunchedEffect(seekFeedbackTick) {
        if (seekFeedbackText != null) {
            delay(seekFeedbackDurationMs)
            seekFeedbackText = null
        }
    }

    LaunchedEffect(showControls) {
        if (showControls) {
            runCatching { playPauseFocusRequester.requestFocus() }
        } else {
            runCatching { rootFocusRequester.requestFocus() }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(PlayerBackdrop)
            .focusRequester(rootFocusRequester)
            .focusable()
            .onPreviewKeyEvent { keyEvent ->
                val isOkKey = keyEvent.key == Key.DirectionCenter || keyEvent.key == Key.Enter || keyEvent.key == Key.NumPadEnter
                if (keyEvent.type == KeyEventType.KeyUp && isOkKey && suppressNextOkKeyUp) {
                    suppressNextOkKeyUp = false
                    return@onPreviewKeyEvent true
                }
                if (keyEvent.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (keyEvent.key) {
                    Key.MediaPlayPause, Key.Spacebar -> {
                        togglePlayPause()
                        true
                    }
                    Key.MediaPlay -> {
                        if (!isPlaying) togglePlayPause() else bumpHud()
                        true
                    }
                    Key.MediaPause -> {
                        if (isPlaying) togglePlayPause() else bumpHud()
                        true
                    }
                    Key.MediaFastForward -> {
                        accumulateSeek(10_000L)
                        true
                    }
                    Key.MediaRewind -> {
                        accumulateSeek(-10_000L)
                        true
                    }
                    Key.MediaNext, Key.ChannelUp -> {
                        switchToNextEpisode()
                        true
                    }
                    Key.MediaPrevious, Key.ChannelDown -> {
                        switchToPreviousEpisode()
                        true
                    }
                    Key.Menu -> {
                        showControls = !showControls
                        if (showControls) hudInteractionTick++
                        true
                    }
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                        if (!showControls) {
                            suppressNextOkKeyUp = true
                            togglePlayPause()
                            true
                        } else {
                            hudInteractionTick++
                            false
                        }
                    }
                    Key.DirectionRight -> {
                        if (!showControls) {
                            accumulateSeek(10_000L)
                            true
                        } else {
                            hudInteractionTick++
                            false
                        }
                    }
                    Key.DirectionLeft -> {
                        if (!showControls) {
                            accumulateSeek(-10_000L)
                            true
                        } else {
                            hudInteractionTick++
                            false
                        }
                    }
                    Key.DirectionUp -> {
                        if (!showControls) {
                            switchToPreviousEpisode()
                            true
                        } else {
                            hudInteractionTick++
                            false
                        }
                    }
                    Key.DirectionDown -> {
                        if (!showControls) {
                            switchToNextEpisode()
                            true
                        } else {
                            hudInteractionTick++
                            false
                        }
                    }
                    else -> false
                }
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {
                    showControls = !showControls
                    if (showControls) hudInteractionTick++
                },
            )
            .testTag("video_player_screen"),
    ) {
        if (isDemoPreview) {
            // Interactive Cinema Preview Stage for sample movies
            Box(modifier = Modifier.fillMaxSize()) {
                MoviePosterArtwork(
                    movie = movie,
                    modifier = Modifier
                        .fillMaxSize()
                        .alpha(0.35f),
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.radialGradient(
                                colors = listOf(Color.Transparent, PlayerBackdrop.copy(alpha = 0.88f)),
                            ),
                        ),
                )
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    SpecBadge(text = "预览模式 · 插入 U 盘播放真实影片", accent = true, darkSurface = true)
                    Text(
                        text = movie.displayTitle,
                        style = MaterialTheme.typography.displaySmall,
                        color = PlayerTextPrimary,
                    )
                    Text(
                        text = if (isPlaying) "正在播放 · ${MediaFilenameParser.formatDuration(currentPositionMs)}" else "已暂停",
                        style = MaterialTheme.typography.titleMedium,
                        color = PlayerAccent,
                    )
                }
            }
        } else {
            // Real Media3 ExoPlayer surface for USB drive movies
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        player = exoPlayer
                        useController = false
                        keepScreenOn = true
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    }
                },
                update = { view ->
                    view.player = exoPlayer
                    view.resizeMode = when (aspectMode) {
                        AspectResizeMode.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                        AspectResizeMode.FILL -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                        AspectResizeMode.ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
        }

        if (pictureOverlayColor.alpha > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(pictureOverlayColor),
            )
        }

        if (isBuffering && playbackError == null) {
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CircularProgressIndicator(color = PlayerAccent, strokeWidth = 3.dp)
                Text(
                    text = stringResource(R.string.player_buffering),
                    style = MaterialTheme.typography.labelLarge,
                    color = PlayerTextPrimary,
                )
            }
        }

        if (playbackError != null) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = PlayerSurface,
                border = BorderStroke(1.dp, CoralAlert),
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(24.dp),
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = stringResource(R.string.player_error_playback),
                        style = MaterialTheme.typography.titleLarge,
                        color = CoralAlert,
                    )
                    Text(
                        text = playbackError.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = PlayerTextSecondary,
                    )
                    TvActionButton(
                        text = stringResource(R.string.action_back),
                        onClick = { exitPlayer() },
                        primary = true,
                        darkSurface = true,
                        testTag = "player_error_back_button",
                    )
                }
            }
        }

        // Floating Seek OSD
        AnimatedVisibility(
            visible = seekFeedbackText != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 80.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = PlayerBackdrop.copy(alpha = 0.88f),
                border = BorderStroke(1.5.dp, PlayerAccent),
                modifier = Modifier.testTag("player_seek_osd"),
            ) {
                Text(
                    text = seekFeedbackText.orEmpty(),
                    style = MaterialTheme.typography.titleMedium,
                    color = PlayerAccent,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                )
            }
        }

        // Compact Seek Preview Bar (shown during continuous Left/Right seeking without popping full menu)
        val previewTarget = pendingSeekTargetMs
        AnimatedVisibility(
            visible = previewTarget != null && !showControls,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 32.dp, vertical = 28.dp),
        ) {
            val safeDur = totalDurationMs.coerceAtLeast(1L)
            val targetPos = (previewTarget ?: currentPositionMs).coerceIn(0L, safeDur)
            val progress = (targetPos.toFloat() / safeDur.toFloat()).coerceIn(0f, 1f)
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = PlayerBackdrop.copy(alpha = 0.90f),
                border = BorderStroke(1.dp, PlayerBorder),
                modifier = Modifier
                    .fillMaxWidth(0.68f)
                    .testTag("player_seek_preview_bar"),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = MediaFilenameParser.formatDuration(targetPos),
                        style = MaterialTheme.typography.labelMedium,
                        color = PlayerAccent,
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(5.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color.White.copy(alpha = 0.22f)),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(progress)
                                .height(5.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(PlayerAccent),
                        )
                    }
                    Text(
                        text = MediaFilenameParser.formatDuration(safeDur),
                        style = MaterialTheme.typography.labelMedium,
                        color = PlayerTextPrimary,
                    )
                }
            }
        }

        // Cinema Playback Controls HUD
        AnimatedVisibility(
            visible = showControls,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                // Top Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .background(
                            Brush.verticalGradient(
                                0.0f to PlayerBackdrop.copy(alpha = 0.9f),
                                1.0f to Color.Transparent,
                            ),
                        )
                        .padding(horizontal = 24.dp, vertical = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    TvActionButton(
                        text = stringResource(R.string.action_back),
                        onClick = { exitPlayer() },
                        icon = Icons.AutoMirrored.Rounded.ArrowBack,
                        primary = false,
                        darkSurface = true,
                        testTag = "player_back_button",
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = movie.displayTitle,
                            style = MaterialTheme.typography.titleLarge,
                            color = PlayerTextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = movie.folderName,
                                style = MaterialTheme.typography.bodySmall,
                                color = PlayerTextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (movie.resolutionBadge.isNotBlank()) {
                                SpecBadge(text = movie.resolutionBadge, accent = movie.isUhd, darkSurface = true)
                            }
                            if (session.playlist.size > 1) {
                                SpecBadge(text = "${currentIndex + 1} / ${session.playlist.size}", darkSurface = true)
                            }
                        }
                    }
                    if (currentPositionMs >= 5_000L) {
                        TvActionButton(
                            text = "从头播放",
                            onClick = { restartFromBeginning() },
                            icon = Icons.Rounded.Replay,
                            primary = false,
                            darkSurface = true,
                            testTag = "player_restart_button",
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                        )
                    }
                }

                // Bottom Control Console
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(
                                0.0f to Color.Transparent,
                                0.3f to PlayerBackdrop.copy(alpha = 0.85f),
                                1.0f to PlayerBackdrop.copy(alpha = 0.96f),
                            ),
                        )
                        .padding(horizontal = 24.dp, vertical = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val safeDuration = totalDurationMs.coerceAtLeast(1L)
                    val displayPos = if (isSeekingManually) sliderDragPositionMs.toLong() else currentPositionMs

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = MediaFilenameParser.formatDuration(displayPos),
                            style = MaterialTheme.typography.labelMedium,
                            color = PlayerAccent,
                        )
                        Slider(
                            value = displayPos.coerceIn(0L, safeDuration).toFloat(),
                            onValueChange = { newVal ->
                                pendingResumeSeekMs = 0L
                                isSeekingManually = true
                                sliderDragPositionMs = newVal
                                bumpHud()
                            },
                            onValueChangeFinished = {
                                pendingResumeSeekMs = 0L
                                val target = sliderDragPositionMs.toLong()
                                if (!isDemoPreview) exoPlayer.seekTo(target)
                                currentPositionMs = target
                                isSeekingManually = false
                                onSaveProgress(movie, target, liveDurationMs())
                                bumpHud()
                            },
                            valueRange = 0f..safeDuration.toFloat(),
                            colors = SliderDefaults.colors(
                                thumbColor = PlayerAccent,
                                activeTrackColor = PlayerAccent,
                                inactiveTrackColor = Color.White.copy(alpha = 0.25f),
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("player_seek_slider"),
                        )
                        Text(
                            text = MediaFilenameParser.formatDuration(totalDurationMs),
                            style = MaterialTheme.typography.labelMedium,
                            color = PlayerTextPrimary,
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            PlayerCircleControlButton(
                                icon = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (isPlaying) stringResource(R.string.player_pause) else stringResource(R.string.player_play),
                                onClick = { togglePlayPause() },
                                isPrimary = true,
                                testTag = "player_play_pause_button",
                                modifier = Modifier.focusRequester(playPauseFocusRequester),
                            )
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TvActionButton(
                                text = picturePreset.label,
                                onClick = {
                                    val presets = PlayerPicturePreset.entries
                                    val nextPreset = presets[(presets.indexOf(picturePreset) + 1) % presets.size]
                                    onSelectPicturePreset(nextPreset)
                                    showTransientFeedback("画质：${nextPreset.label}", durationMs = 1_800L)
                                    bumpHud()
                                },
                                icon = Icons.Rounded.Tune,
                                primary = false,
                                darkSurface = true,
                                testTag = "player_picture_preset_button",
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            )

                            TvActionButton(
                                text = "${speedOptions[speedIndex]}x",
                                onClick = {
                                    speedIndex = (speedIndex + 1) % speedOptions.size
                                    if (!isDemoPreview) {
                                        exoPlayer.playbackParameters = PlaybackParameters(speedOptions[speedIndex])
                                    }
                                    bumpHud()
                                },
                                icon = Icons.Rounded.Speed,
                                primary = false,
                                darkSurface = true,
                                testTag = "player_speed_button",
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            )

                            TvActionButton(
                                text = aspectMode.label,
                                onClick = {
                                    val modes = AspectResizeMode.entries
                                    aspectMode = modes[(modes.indexOf(aspectMode) + 1) % modes.size]
                                    bumpHud()
                                },
                                icon = Icons.Rounded.AspectRatio,
                                primary = false,
                                darkSurface = true,
                                testTag = "player_aspect_button",
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            )
                        }
                    }

                    Text(
                        text = stringResource(R.string.player_remote_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = PlayerTextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun PlayerCircleControlButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier,
    isPrimary: Boolean = false,
) {
    val size = if (isPrimary) 56.dp else 48.dp
    TvFocusableSurface(
        onClick = onClick,
        shape = CircleShape,
        containerColor = if (isPrimary) PlayerAccent else PlayerSurface,
        focusedContainerColor = if (isPrimary) Color(0xFF7DD3FC) else PlayerAccent,
        focusedScale = 1.12f,
        modifier = modifier
            .size(size)
            .testTag(testTag),
    ) { isFocused ->
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (isPrimary || isFocused) Color(0xFF071320) else PlayerTextPrimary,
                modifier = Modifier.size(if (isPrimary) 30.dp else 24.dp),
            )
        }
    }
}
