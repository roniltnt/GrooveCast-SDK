package com.groovecast.demo.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.groovecast.demo.viewmodel.PlayerViewModel
import com.groovecast.sdk.api.models.PlaybackState
import com.groovecast.sdk.api.models.TrackInfo

// Colors cycle if there are more tracks than entries in this list.
private val TRACK_GRADIENTS: List<Pair<Color, Color>> = listOf(
    Color(0xFF6A11CB) to Color(0xFF2575FC),
    Color(0xFFF7971E) to Color(0xFFFFD200),
    Color(0xFF11998E) to Color(0xFF38EF7D),
    Color(0xFFEB3349) to Color(0xFFF45C43),
    Color(0xFF43C6AC) to Color(0xFF191654)
)

private fun trackGradient(index: Int): Pair<Color, Color> =
    TRACK_GRADIENTS[index % TRACK_GRADIENTS.size]

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen(
    viewModel: PlayerViewModel,
    modifier:  Modifier = Modifier
) {
    val playbackState by viewModel.playbackState.collectAsStateWithLifecycle()
    val selectedIndex by viewModel.selectedIndex.collectAsStateWithLifecycle()

    // Auto-advance when the current track ends
    LaunchedEffect(playbackState) {
        if (playbackState is PlaybackState.Ended) {
            viewModel.skipNext()
        }
    }

    val snackbarHostState = remember { SnackbarHostState() }

    // Surface errors via a Snackbar rather than an inline crash / empty screen
    LaunchedEffect(playbackState) {
        if (playbackState is PlaybackState.Error) {
            snackbarHostState.showSnackbar(
                message = (playbackState as PlaybackState.Error).message
            )
        }
    }

    Scaffold(
        modifier     = modifier,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar       = {
            TopAppBar(
                title  = {
                    Text(
                        text       = "GrooveCast Demo",
                        fontWeight = FontWeight.Bold
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor    = MaterialTheme.colorScheme.primary,
                    titleContentColor = MaterialTheme.colorScheme.onPrimary
                )
            )
        }
    ) { innerPadding ->

        LazyColumn(
            modifier            = Modifier.fillMaxSize(),
            contentPadding      = PaddingValues(
                top    = innerPadding.calculateTopPadding(),
                bottom = 32.dp
            ),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {

            item {
                NowPlayingSection(
                    playbackState = playbackState,
                    selectedIndex = selectedIndex,
                    demoTracks    = viewModel.demoTracks,
                    onToggle      = viewModel::togglePlayPause,
                    onNext        = viewModel::skipNext,
                    onPrevious    = viewModel::skipPrevious,
                    onSeek        = viewModel::seekTo
                )
            }

            item {
                Row(
                    modifier              = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment     = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    HorizontalDivider(modifier = Modifier.weight(1f))
                    Text(
                        text  = "  TRACKS  ",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    HorizontalDivider(modifier = Modifier.weight(1f))
                }
            }

            itemsIndexed(viewModel.demoTracks) { index, track ->
                TrackListItem(
                    track      = track,
                    index      = index,
                    isSelected = index == selectedIndex,
                    isPlaying  = playbackState is PlaybackState.Playing
                            && index == selectedIndex,
                    onClick    = { viewModel.selectAndPlay(index) }
                )
            }
        }
    }
}

@Composable
private fun NowPlayingSection(
    playbackState: PlaybackState,
    selectedIndex: Int,
    demoTracks:    List<TrackInfo>,
    onToggle:      () -> Unit,
    onNext:        () -> Unit,
    onPrevious:    () -> Unit,
    onSeek:        (Float) -> Unit
) {
    val track      = playbackState.currentTrack ?: demoTracks.getOrNull(selectedIndex)
    val positionMs = playbackState.positionMs
    val durationMs = track?.durationMs ?: 0L
    val progress   = if (durationMs > 0L) positionMs.toFloat() / durationMs else 0f

    val isLoading = playbackState is PlaybackState.Loading
    val isPlaying = playbackState is PlaybackState.Playing

    // Seek-drag state lives here so the Slider feels responsive.
    // We update a local float during drag and only call onSeek on finger-up.
    var isDragging   by remember { mutableStateOf(false) }
    var dragProgress by remember { mutableFloatStateOf(0f) }
    val displayProgress = if (isDragging) dragProgress else progress

    Column(
        modifier            = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {

        AlbumArtBox(
            trackIndex = selectedIndex,
            isLoading  = isLoading,
            modifier   = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(20.dp))
        )

        Spacer(Modifier.height(20.dp))

        Text(
            text       = track?.title ?: "Select a track below",
            style      = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            maxLines   = 1,
            overflow   = TextOverflow.Ellipsis
        )

        Spacer(Modifier.height(4.dp))

        Text(
            text     = track?.artist ?: "—",
            style    = MaterialTheme.typography.bodyLarge,
            color    = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        track?.genre?.let { genre ->
            Spacer(Modifier.height(8.dp))
            SuggestionChip(
                onClick = {},
                label   = { Text(genre, style = MaterialTheme.typography.labelSmall) }
            )
        }

        // Shows the first 8 chars of the live session ID — useful to verify
        // that each AudioMetrics.play() generates a fresh UUID in Logcat.
        playbackState.sessionId?.let { sid ->
            Spacer(Modifier.height(6.dp))
            Text(
                text  = "Session: ${sid.take(8)}…",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline
            )
        }

        Spacer(Modifier.height(20.dp))

        Slider(
            value              = displayProgress.coerceIn(0f, 1f),
            onValueChange      = { v ->
                isDragging   = true
                dragProgress = v
            },
            onValueChangeFinished = {
                isDragging = false
                onSeek(dragProgress)
            },
            enabled  = durationMs > 0L && !isLoading,
            modifier = Modifier.fillMaxWidth(),
            colors   = SliderDefaults.colors(
                thumbColor         = MaterialTheme.colorScheme.primary,
                activeTrackColor   = MaterialTheme.colorScheme.primary,
                inactiveTrackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.15f)
            )
        )

        Row(
            modifier              = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            val displayMs = if (isDragging) (dragProgress * durationMs).toLong() else positionMs
            Text(
                text  = formatMs(displayMs),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text  = if (durationMs > 0L) formatMs(durationMs) else "Live",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Spacer(Modifier.height(24.dp))

        Row(
            modifier              = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment     = Alignment.CenterVertically
        ) {
            IconButton(onClick = onPrevious, modifier = Modifier.size(52.dp)) {
                Icon(
                    imageVector        = Icons.Filled.SkipPrevious,
                    contentDescription = "Previous / Restart",
                    modifier           = Modifier.size(38.dp),
                    tint               = MaterialTheme.colorScheme.onSurface
                )
            }

            FloatingActionButton(
                onClick        = onToggle,
                containerColor = MaterialTheme.colorScheme.primary,
                modifier       = Modifier.size(68.dp)
            ) {
                if (isLoading) {
                    CircularProgressIndicator(
                        modifier    = Modifier.size(30.dp),
                        color       = MaterialTheme.colorScheme.onPrimary,
                        strokeWidth = 3.dp
                    )
                } else {
                    Icon(
                        imageVector        = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (isPlaying) "Pause" else "Play",
                        modifier           = Modifier.size(40.dp),
                        tint               = MaterialTheme.colorScheme.onPrimary
                    )
                }
            }

            IconButton(onClick = onNext, modifier = Modifier.size(52.dp)) {
                Icon(
                    imageVector        = Icons.Filled.SkipNext,
                    contentDescription = "Next",
                    modifier           = Modifier.size(38.dp),
                    tint               = MaterialTheme.colorScheme.onSurface
                )
            }
        }

        // The SnackbarHost handles most errors, but this gives a persistent
        // visible hint if the user misses the Snackbar.
        AnimatedVisibility(
            visible = playbackState is PlaybackState.Error,
            enter   = fadeIn(),
            exit    = fadeOut()
        ) {
            (playbackState as? PlaybackState.Error)?.let { err ->
                Text(
                    text     = "⚠ ${err.message}",
                    style    = MaterialTheme.typography.bodySmall,
                    color    = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
        }
    }
}

@Composable
private fun AlbumArtBox(
    trackIndex: Int,
    isLoading:  Boolean,
    modifier:   Modifier = Modifier
) {
    val (startColor, endColor) = trackGradient(trackIndex)

    Box(
        contentAlignment = Alignment.Center,
        modifier         = modifier.background(
            Brush.linearGradient(listOf(startColor, endColor))
        )
    ) {
        Icon(
            imageVector        = Icons.Filled.MusicNote,
            contentDescription = null,
            tint               = Color.White.copy(alpha = 0.35f),
            modifier           = Modifier.size(100.dp)
        )

        AnimatedVisibility(visible = isLoading) {
            CircularProgressIndicator(
                color       = Color.White,
                strokeWidth = 4.dp,
                modifier    = Modifier.size(56.dp)
            )
        }
    }
}

@Composable
private fun TrackListItem(
    track:      TrackInfo,
    index:      Int,
    isSelected: Boolean,
    isPlaying:  Boolean,
    onClick:    () -> Unit
) {
    val (startColor, endColor) = trackGradient(index)

    val rowBackground = if (isSelected)
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
    else
        Color.Transparent

    Row(
        modifier          = Modifier
            .fillMaxWidth()
            .background(rowBackground)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier         = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(Brush.linearGradient(listOf(startColor, endColor)))
        ) {
            if (isPlaying) {
                PlayingIndicator()
            } else {
                Text(
                    text       = "${index + 1}",
                    style      = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color      = Color.White
                )
            }
        }

        Spacer(Modifier.width(14.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text       = track.title,
                style      = MaterialTheme.typography.bodyMedium,
                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                maxLines   = 1,
                overflow   = TextOverflow.Ellipsis
            )
            Text(
                text     = track.artist,
                style    = MaterialTheme.typography.bodySmall,
                color    = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(Modifier.width(8.dp))

        Text(
            text  = track.durationLabel,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun PlayingIndicator() {
    val transition = rememberInfiniteTransition(label = "playing_pulse")
    val alpha by transition.animateFloat(
        initialValue  = 0.35f,
        targetValue   = 1.0f,
        animationSpec = infiniteRepeatable(
            animation  = tween(durationMillis = 700, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "icon_alpha"
    )
    Icon(
        imageVector        = Icons.Filled.MusicNote,
        contentDescription = "Now playing",
        tint               = Color.White.copy(alpha = alpha),
        modifier           = Modifier.size(20.dp)
    )
}

private fun formatMs(ms: Long): String {
    val totalSeconds = (ms / 1_000L).coerceAtLeast(0L)
    val minutes      = totalSeconds / 60
    val seconds      = totalSeconds % 60
    return "$minutes:${seconds.toString().padStart(2, '0')}"
}
