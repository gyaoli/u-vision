package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil.compose.SubcomposeAsyncImage
import com.example.R
import com.example.data.model.UsbMediaFile
import com.example.data.sample.SampleUsbMediaData
import com.example.data.usb.MediaFilenameParser
import com.example.ui.theme.CinemaAccent
import com.example.ui.theme.CinemaAccentHover
import com.example.ui.theme.CinemaAccentSoft
import com.example.ui.theme.CinemaDivider
import com.example.ui.theme.CinemaOnAccent
import com.example.ui.theme.CinemaSidebar
import com.example.ui.theme.CinemaSurfaceHover
import com.example.ui.theme.CinemaSurfaceSoft
import com.example.ui.theme.LocalCinemaPalette
import com.example.ui.theme.PlayerAccent
import com.example.ui.theme.PlayerBorder
import com.example.ui.theme.PlayerSurface
import com.example.ui.theme.PlayerTextPrimary
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import java.io.File

@Composable
fun TvFocusableSurface(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onFocused: () -> Unit = {},
    shape: Shape = RoundedCornerShape(10.dp),
    containerColor: Color = PlayerSurface,
    focusedContainerColor: Color = PlayerAccent,
    focusedScale: Float = 1.07f,
    unfocusedBorderColor: Color = PlayerBorder,
    focusedBorderColor: Color = Color.White,
    content: @Composable (isFocused: Boolean) -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()

    LaunchedEffect(isFocused) {
        if (isFocused) onFocused()
    }

    val scale by animateFloatAsState(
        targetValue = if (isFocused) focusedScale else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.74f),
        label = "flat_focus_scale",
    )
    val shadowElev by animateDpAsState(
        targetValue = if (isFocused) 8.dp else 0.dp,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "flat_focus_elevation",
    )
    val borderColor by animateColorAsState(
        targetValue = if (isFocused) focusedBorderColor else unfocusedBorderColor,
        label = "flat_focus_border",
    )
    val bgColor by animateColorAsState(
        targetValue = if (isFocused) focusedContainerColor else containerColor,
        label = "flat_focus_bg",
    )

    Surface(
        shape = shape,
        color = bgColor,
        tonalElevation = 0.dp,
        shadowElevation = shadowElev,
        border = BorderStroke(if (isFocused) 2.5.dp else 1.dp, borderColor),
        modifier = modifier
            .zIndex(if (isFocused) 3f else 0f)
            .scale(scale)
            .minimumInteractiveComponentSize()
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
    ) {
        content(isFocused)
    }
}

@Composable
fun TvActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    primary: Boolean = true,
    darkSurface: Boolean = false,
    testTag: String,
    contentPadding: PaddingValues = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()

    val scale by animateFloatAsState(
        targetValue = if (isFocused) 1.06f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.74f),
        label = "action_btn_scale",
    )
    val shadowElev by animateDpAsState(
        targetValue = if (isFocused) 8.dp else 0.dp,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "action_btn_elevation",
    )
    val bgColor by animateColorAsState(
        targetValue = when {
            darkSurface && primary && isFocused -> PlayerAccent.copy(alpha = 0.88f)
            darkSurface && primary -> PlayerAccent
            darkSurface && isFocused -> PlayerBorder
            darkSurface -> PlayerSurface
            primary && isFocused -> CinemaAccent
            primary -> CinemaAccentSoft
            isFocused -> CinemaSurfaceHover
            else -> CinemaSidebar
        },
        label = "action_btn_bg",
    )
    val fgColor by animateColorAsState(
        targetValue = when {
            darkSurface && primary -> CinemaOnAccent
            darkSurface -> PlayerTextPrimary
            primary && isFocused -> CinemaOnAccent
            primary -> CinemaAccent
            isFocused -> CinemaAccent
            else -> TextPrimary
        },
        label = "action_btn_fg",
    )
    val borderColor by animateColorAsState(
        targetValue = when {
            darkSurface && isFocused -> Color.White
            darkSurface -> PlayerBorder
            primary && isFocused -> Color.White.copy(alpha = 0.9f)
            primary -> CinemaAccent.copy(alpha = 0.65f)
            isFocused -> CinemaAccent
            else -> CinemaDivider
        },
        label = "action_btn_border",
    )

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = bgColor,
        tonalElevation = 0.dp,
        shadowElevation = shadowElev,
        border = BorderStroke(if (isFocused) 2.5.dp else 1.dp, borderColor),
        modifier = modifier
            .zIndex(if (isFocused) 2f else 0f)
            .scale(scale)
            .testTag(testTag)
            .minimumInteractiveComponentSize()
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
                indication = androidx.compose.material3.ripple(),
                onClick = onClick,
            )
            .focusable(interactionSource = interactionSource),
    ) {
        Row(
            modifier = Modifier.padding(contentPadding),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = fgColor,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = fgColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun SpecBadge(
    text: String,
    accent: Boolean = false,
    darkSurface: Boolean = true,
    modifier: Modifier = Modifier,
) {
    if (text.isBlank()) return
    val bg = when {
        darkSurface && accent -> PlayerAccent.copy(alpha = 0.2f)
        darkSurface -> PlayerSurface
        accent -> CinemaAccentSoft
        else -> CinemaSurfaceSoft
    }
    val border = when {
        darkSurface && accent -> PlayerAccent.copy(alpha = 0.65f)
        darkSurface -> PlayerBorder
        accent -> CinemaAccent.copy(alpha = 0.35f)
        else -> CinemaDivider
    }
    val fg = when {
        darkSurface && accent -> PlayerAccent
        darkSurface -> PlayerTextPrimary
        accent -> CinemaAccent
        else -> TextSecondary
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            maxLines = 1,
        )
    }
}

/**
 * Clean, airy, flat 2:3 movie poster card: compact cover artwork + crisp title underneath.
 * Automatically brings the entire card (poster + title) into view when focused by a TV remote.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun FlatMoviePosterCard(
    movie: UsbMediaFile,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onFocused: () -> Unit = {},
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val bringIntoViewRequester = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    val episodeCenterLabel = remember(movie.displayTitle, movie.originalFileName, movie.seasonEpisodeTag) {
        MediaFilenameParser.extractEpisodeDisplayLabel(
            displayTitle = movie.displayTitle,
            originalFileName = movie.originalFileName,
            seasonEpisodeTag = movie.seasonEpisodeTag,
        )
    }
    val scale by animateFloatAsState(
        targetValue = if (isFocused) 1.06f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.74f),
        label = "poster_scale",
    )
    val posterElevation by animateDpAsState(
        targetValue = if (isFocused) 10.dp else 0.dp,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "poster_elevation",
    )
    val posterBorderColor by animateColorAsState(
        targetValue = if (isFocused) CinemaAccent else CinemaDivider.copy(alpha = 0.65f),
        label = "poster_border",
    )

    LaunchedEffect(isFocused) {
        if (isFocused) {
            onFocused()
            bringIntoViewRequester.bringIntoView()
        }
    }

    Column(
        modifier = modifier
            .zIndex(if (isFocused) 4f else 0f)
            .bringIntoViewRequester(bringIntoViewRequester)
            .scale(scale)
            .testTag("movie_card_${movie.uriString.hashCode()}")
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
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .shadow(
                    elevation = posterElevation,
                    shape = RoundedCornerShape(10.dp),
                    ambientColor = CinemaAccent.copy(alpha = 0.28f),
                    spotColor = CinemaAccent.copy(alpha = 0.38f),
                )
                .clip(RoundedCornerShape(10.dp))
                .background(CinemaSurfaceSoft)
                .border(
                    width = if (isFocused) 3.dp else 1.dp,
                    color = posterBorderColor,
                    shape = RoundedCornerShape(10.dp),
                ),
            contentAlignment = Alignment.Center,
        ) {
            MoviePosterArtwork(
                movie = movie,
                isFocused = isFocused,
                modifier = Modifier.fillMaxSize(),
            )

            // Display ONLY the centered episode number on the cover (no year or title overlay)
            if (!episodeCenterLabel.isNullOrBlank()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0x8C0B1220))
                        .border(
                            width = 1.dp,
                            color = Color.White.copy(alpha = 0.28f),
                            shape = RoundedCornerShape(10.dp),
                        )
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                        .testTag("poster_episode_center_badge"),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = episodeCenterLabel,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = Color.White,
                        maxLines = 1,
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            text = movie.displayTitle,
            style = MaterialTheme.typography.labelLarge.copy(
                fontWeight = if (isFocused) FontWeight.Bold else FontWeight.Medium,
            ),
            color = if (isFocused) CinemaAccent else TextPrimary,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
        )

        // Compact watch progress bar + percentage directly below unfinished movies
        PosterWatchProgressBar(
            movie = movie,
            isFocused = isFocused,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
        )
    }
}

/**
 * Mini progress bar with percentage label placed underneath each movie card in the poster wall
 * to clearly indicate unfinished playback progress (1%–99%).
 */
@Composable
private fun PosterWatchProgressBar(
    movie: UsbMediaFile,
    isFocused: Boolean,
    modifier: Modifier = Modifier,
) {
    if (!movie.isPartiallyWatched) {
        return
    }

    val progressPercent = movie.playbackProgressPercent
    val animatedFraction by animateFloatAsState(
        targetValue = movie.playbackProgressFraction.coerceIn(0.02f, 0.99f),
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "poster_watch_progress_fraction",
    )
    val fillColor by animateColorAsState(
        targetValue = if (isFocused) CinemaAccent else CinemaAccent.copy(alpha = 0.85f),
        label = "poster_watch_progress_fill",
    )
    val percentTextColor by animateColorAsState(
        targetValue = if (isFocused) CinemaAccent else TextSecondary,
        label = "poster_watch_progress_text",
    )

    Row(
        modifier = modifier
            .semantics(mergeDescendants = true) {
                contentDescription = "已观看 $progressPercent%"
            }
            .testTag("poster_progress_bar_${movie.uriString.hashCode()}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .height(4.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(if (isFocused) CinemaAccentSoft else CinemaDivider),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(animatedFraction)
                    .height(4.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(fillColor),
            )
        }

        Text(
            text = "$progressPercent%",
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 10.sp,
                fontWeight = if (isFocused) FontWeight.Bold else FontWeight.SemiBold,
                fontFeatureSettings = "tnum",
            ),
            color = percentTextColor,
            maxLines = 1,
        )
    }
}

@Composable
fun MoviePosterArtwork(
    movie: UsbMediaFile,
    modifier: Modifier = Modifier,
    isFocused: Boolean = false,
) {
    val posterPath = movie.posterPath
    when {
        posterPath != null && posterPath.startsWith(SampleUsbMediaData.RES_POSTER_PREFIX) -> {
            EditorialMinimalistPoster(
                artStyle = "scifi",
                modifier = modifier,
            )
        }
        posterPath != null && posterPath.startsWith(SampleUsbMediaData.ART_POSTER_PREFIX) -> {
            EditorialMinimalistPoster(
                artStyle = posterPath.removePrefix(SampleUsbMediaData.ART_POSTER_PREFIX),
                modifier = modifier,
            )
        }
        !posterPath.isNullOrBlank() -> {
            val model = remember(posterPath) {
                if (posterPath.startsWith("content://") || posterPath.startsWith("file://")) posterPath else File(posterPath)
            }
            SubcomposeAsyncImage(
                model = model,
                contentDescription = movie.displayTitle,
                contentScale = ContentScale.Crop,
                modifier = modifier,
                loading = {
                    TvPosterLoadingShimmer(
                        isFocused = isFocused,
                        modifier = Modifier.fillMaxSize(),
                    )
                },
                error = {
                    DefaultPosterPlaceholder(
                        title = movie.displayTitle,
                        isFocused = isFocused,
                        modifier = Modifier.fillMaxSize(),
                    )
                },
            )
        }
        else -> {
            DefaultPosterPlaceholder(
                title = movie.displayTitle,
                isFocused = isFocused,
                modifier = modifier,
            )
        }
    }
}

@Composable
private fun DefaultPosterPlaceholder(
    title: String,
    isFocused: Boolean,
    modifier: Modifier = Modifier,
) {
    val surfaceTop = if (isFocused) CinemaAccentSoft else CinemaSurfaceSoft
    val surfaceBottom = CinemaSurfaceHover
    Box(
        modifier = modifier.background(
            Brush.verticalGradient(
                colors = listOf(surfaceTop, surfaceBottom),
            ),
        ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Rounded.Movie,
            contentDescription = title,
            tint = if (isFocused) CinemaAccent.copy(alpha = 0.85f) else TextSecondary.copy(alpha = 0.5f),
            modifier = Modifier.size(36.dp),
        )
    }
}

/**
 * Translucent TV-focused shimmer animation shown inside a poster cover while its bitmap is decoding
 * from USB / external storage, preventing blank flashes during fast remote scrolling.
 */
@Composable
fun TvPosterLoadingShimmer(
    isFocused: Boolean,
    modifier: Modifier = Modifier,
) {
    val isDark = LocalCinemaPalette.current.isDark
    val infiniteTransition = rememberInfiniteTransition(label = "poster_shimmer_transition")
    val shimmerProgress by infiniteTransition.animateFloat(
        initialValue = -0.6f,
        targetValue = 1.6f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1250, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "poster_shimmer_progress",
    )
    val pulseAlpha by infiniteTransition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.82f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 850, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "poster_pulse_alpha",
    )

    val baseColor = if (isFocused) CinemaAccentSoft else CinemaSurfaceSoft
    val highlightColor = when {
        isDark && isFocused -> Color.White.copy(alpha = 0.22f)
        isDark -> Color.White.copy(alpha = 0.12f)
        isFocused -> Color.White.copy(alpha = 0.82f)
        else -> Color.White.copy(alpha = 0.65f)
    }
    val accentGlow = CinemaAccent.copy(alpha = if (isFocused) 0.32f else 0.14f)
    val ringFill = if (isDark) Color.White.copy(alpha = 0.1f * pulseAlpha) else Color.White.copy(alpha = 0.45f * pulseAlpha)

    Box(
        modifier = modifier
            .background(baseColor)
            .testTag("tv_poster_loading_shimmer"),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val startX = w * shimmerProgress
            val startY = h * shimmerProgress
            val bandSpan = w * 0.65f

            drawRect(
                brush = Brush.linearGradient(
                    colors = listOf(
                        baseColor,
                        accentGlow,
                        highlightColor,
                        accentGlow,
                        baseColor,
                    ),
                    start = Offset(startX - bandSpan, startY - bandSpan),
                    end = Offset(startX + bandSpan, startY + bandSpan),
                ),
            )
        }

        // Translucent TV focus ring & emblem in the center while loading
        Box(
            modifier = Modifier
                .size(46.dp)
                .clip(CircleShape)
                .background(ringFill)
                .border(
                    width = 1.5.dp,
                    color = CinemaAccent.copy(alpha = 0.65f * pulseAlpha),
                    shape = CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Movie,
                contentDescription = null,
                tint = CinemaAccent.copy(alpha = 0.8f * pulseAlpha),
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

/**
 * Full-grid TV skeleton screen with an animated focus-highlighted lead card and translucent shimmer
 * across all placeholder posters so the right pane never looks empty while scanning USB storage.
 */
@Composable
fun TvPosterSkeletonGrid(
    columns: Int,
    horizontalPad: Dp,
    itemSpacing: Dp,
    modifier: Modifier = Modifier,
) {
    val skeletonCount = (columns * 3).coerceIn(9, 15)
    val infiniteTransition = rememberInfiniteTransition(label = "skeleton_grid_transition")
    val barAlpha by infiniteTransition.animateFloat(
        initialValue = 0.30f,
        targetValue = 0.48f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "skeleton_bar_alpha",
    )

    LazyVerticalGrid(
        columns = GridCells.Fixed(columns),
        userScrollEnabled = false,
        modifier = modifier
            .fillMaxSize()
            .testTag("tv_poster_skeleton_grid"),
        contentPadding = PaddingValues(
            start = horizontalPad,
            end = horizontalPad,
            top = 16.dp,
            bottom = 32.dp,
        ),
        horizontalArrangement = Arrangement.spacedBy(itemSpacing),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        items(count = skeletonCount, key = { index -> "skeleton_poster_$index" }) { index ->
            val isLeadFocusSkeleton = index == 0
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.zIndex(if (isLeadFocusSkeleton) 3f else 0f),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                        .shadow(
                            elevation = if (isLeadFocusSkeleton) 9.dp else 0.dp,
                            shape = RoundedCornerShape(10.dp),
                            ambientColor = CinemaAccent.copy(alpha = 0.3f),
                            spotColor = CinemaAccent.copy(alpha = 0.4f),
                        )
                        .clip(RoundedCornerShape(10.dp))
                        .border(
                            width = if (isLeadFocusSkeleton) 2.5.dp else 1.dp,
                            color = if (isLeadFocusSkeleton) {
                                CinemaAccent.copy(alpha = barAlpha)
                            } else {
                                CinemaDivider
                            },
                            shape = RoundedCornerShape(10.dp),
                        ),
                ) {
                    TvPosterLoadingShimmer(
                        isFocused = isLeadFocusSkeleton,
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Centered title skeleton pill matching the centered 2-line movie title layout
                Box(
                    modifier = Modifier
                        .fillMaxWidth(if (index % 2 == 0) 0.74f else 0.58f)
                        .height(12.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(
                            if (isLeadFocusSkeleton) {
                                CinemaAccent.copy(alpha = 0.28f * barAlpha)
                            } else {
                                CinemaSurfaceSoft.copy(alpha = barAlpha)
                            },
                        ),
                )
            }
        }
    }
}

/**
 * Clean minimalist vector poster art without any year or title text overlay.
 */
@Composable
private fun EditorialMinimalistPoster(
    artStyle: String,
    modifier: Modifier = Modifier,
) {
    val palette = when (artStyle) {
        "eclipse" -> Triple(Color(0xFF0F1D3A), Color(0xFF28588E), Color(0xFFF5C76B))
        "orbit" -> Triple(Color(0xFF102A43), Color(0xFF1E6091), Color(0xFF67E8F9))
        "horizon" -> Triple(Color(0xFF2B233E), Color(0xFFC26A4A), Color(0xFFFDE68A))
        "prism" -> Triple(Color(0xFF1E293B), Color(0xFF475569), Color(0xFFFB923C))
        "dawn" -> Triple(Color(0xFF1E3A5F), Color(0xFF60A5FA), Color(0xFFF8FAFC))
        "cloud" -> Triple(Color(0xFF155E75), Color(0xFF38BDF8), Color(0xFFFEF9C3))
        "doorway" -> Triple(Color(0xFF1D4ED8), Color(0xFF60A5FA), Color(0xFFFDE047))
        "alpine" -> Triple(Color(0xFF065F46), Color(0xFF14B8A6), Color(0xFFECFDF5))
        "crimson" -> Triple(Color(0xFF450A0A), Color(0xFF991B1B), Color(0xFFFCA5A5))
        "slate" -> Triple(Color(0xFF0F172A), Color(0xFF334155), Color(0xFF94A3B8))
        "jade" -> Triple(Color(0xFF064E3B), Color(0xFF0F766E), Color(0xFFA7F3D0))
        "amber" -> Triple(Color(0xFF451A03), Color(0xFFB45309), Color(0xFFFDE68A))
        "indigo" -> Triple(Color(0xFF1E1B4B), Color(0xFF4338CA), Color(0xFFC7D2FE))
        "terracotta" -> Triple(Color(0xFF431407), Color(0xFF9A3412), Color(0xFFFDBA74))
        "midnight" -> Triple(Color(0xFF172554), Color(0xFF1E40AF), Color(0xFF93C5FD))
        "sunset" -> Triple(Color(0xFF4C1D95), Color(0xFFDB2777), Color(0xFFFDE047))
        else -> Triple(Color(0xFF1E3A8A), Color(0xFF3B82F6), Color(0xFFE0F2FE))
    }

    Box(modifier = modifier) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(palette.first, palette.second),
                ),
            )
            val w = size.width
            val h = size.height

            when (artStyle) {
                "eclipse" -> {
                    drawCircle(
                        color = palette.third.copy(alpha = 0.85f),
                        radius = w * 0.28f,
                        center = Offset(w * 0.5f, h * 0.38f),
                    )
                    drawCircle(
                        color = palette.first,
                        radius = w * 0.245f,
                        center = Offset(w * 0.5f, h * 0.38f),
                    )
                    drawOval(
                        color = palette.third.copy(alpha = 0.45f),
                        topLeft = Offset(w * 0.1f, h * 0.35f),
                        size = Size(w * 0.8f, h * 0.08f),
                        style = Stroke(width = 3f),
                    )
                }
                "orbit" -> {
                    drawCircle(
                        color = palette.third.copy(alpha = 0.28f),
                        radius = w * 0.44f,
                        center = Offset(w * 0.5f, h * 0.88f),
                    )
                    drawCircle(
                        color = palette.third.copy(alpha = 0.85f),
                        radius = w * 0.09f,
                        center = Offset(w * 0.68f, h * 0.28f),
                    )
                    drawArc(
                        color = Color.White.copy(alpha = 0.45f),
                        startAngle = 190f,
                        sweepAngle = 160f,
                        useCenter = false,
                        topLeft = Offset(w * 0.08f, h * 0.18f),
                        size = Size(w * 0.84f, h * 0.55f),
                        style = Stroke(width = 2.5f),
                    )
                }
                "doorway" -> {
                    drawRect(
                        color = palette.third.copy(alpha = 0.9f),
                        topLeft = Offset(w * 0.33f, h * 0.22f),
                        size = Size(w * 0.34f, h * 0.44f),
                    )
                    drawRect(
                        color = palette.first.copy(alpha = 0.72f),
                        topLeft = Offset(w * 0.37f, h * 0.25f),
                        size = Size(w * 0.26f, h * 0.41f),
                    )
                }
                "alpine" -> {
                    val mountain = Path().apply {
                        moveTo(0f, h * 0.74f)
                        lineTo(w * 0.32f, h * 0.36f)
                        lineTo(w * 0.56f, h * 0.58f)
                        lineTo(w * 0.78f, h * 0.28f)
                        lineTo(w, h * 0.66f)
                        lineTo(w, h)
                        lineTo(0f, h)
                        close()
                    }
                    drawPath(mountain, color = palette.first.copy(alpha = 0.65f))
                    drawCircle(
                        color = palette.third.copy(alpha = 0.85f),
                        radius = w * 0.11f,
                        center = Offset(w * 0.26f, h * 0.22f),
                    )
                }
                else -> {
                    drawCircle(
                        color = palette.third.copy(alpha = 0.8f),
                        radius = w * 0.22f,
                        center = Offset(w * 0.5f, h * 0.36f),
                    )
                    drawRect(
                        color = Color.Black.copy(alpha = 0.2f),
                        topLeft = Offset(0f, h * 0.62f),
                        size = Size(w, h * 0.38f),
                    )
                }
            }
        }
    }
}
