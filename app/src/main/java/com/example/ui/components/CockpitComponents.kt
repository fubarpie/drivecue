package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Forward30
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.ActivePlaybackState
import com.example.data.model.DialoguePhase
import com.example.data.model.MediaCategory
import com.example.ui.theme.EmeraldReady
import kotlin.math.PI
import kotlin.math.sin

@Composable
fun MediaCategory.accentColor(): Color = when (this) {
    MediaCategory.MUSIC -> MaterialTheme.colorScheme.primary
    MediaCategory.PODCASTS -> MaterialTheme.colorScheme.secondary
    MediaCategory.AUDIOBOOKS -> MaterialTheme.colorScheme.tertiary
}

fun MediaCategory.icon(): ImageVector = when (this) {
    MediaCategory.MUSIC -> Icons.Rounded.LibraryMusic
    MediaCategory.PODCASTS -> Icons.Rounded.Podcasts
    MediaCategory.AUDIOBOOKS -> Icons.Rounded.MenuBook
}

@Composable
fun StatusPill(
    label: String,
    dotColor: Color,
    modifier: Modifier = Modifier,
    containerColor: Color = dotColor.copy(alpha = 0.14f),
    textColor: Color = dotColor
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(containerColor)
            .border(1.dp, dotColor.copy(alpha = 0.28f), RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(dotColor)
        )
        Text(
            text = label.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = textColor,
            maxLines = 1
        )
    }
}

@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        androidx.compose.foundation.layout.Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        if (trailing != null) trailing()
    }
}

@Composable
fun CategoryIconBadge(
    category: MediaCategory,
    size: Dp = 44.dp,
    iconSize: Dp = 22.dp
) {
    val accent = category.accentColor()
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(14.dp))
            .background(accent.copy(alpha = 0.14f))
            .border(1.dp, accent.copy(alpha = 0.3f), RoundedCornerShape(14.dp)),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = category.icon(),
            contentDescription = category.displayName,
            tint = accent,
            modifier = Modifier.size(iconSize)
        )
    }
}

/**
 * Custom Canvas voice/audio orb visualizing the live state of DriveCue's voice engine.
 */
@Composable
fun AnimatedVoiceOrb(
    phase: DialoguePhase,
    modifier: Modifier = Modifier,
    orbSize: Dp = 176.dp
) {
    val transition = rememberInfiniteTransition(label = "voice_orb")
    val wavePhase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = when (phase) {
                    DialoguePhase.SPEAKING -> 1100
                    DialoguePhase.LISTENING -> 900
                    DialoguePhase.BROWSING_APP -> 1600
                    else -> 2800
                },
                easing = LinearEasing
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "wave_phase"
    )
    val pulse by transition.animateFloat(
        initialValue = 0.88f,
        targetValue = 1.06f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = when (phase) {
                    DialoguePhase.LISTENING -> 750
                    DialoguePhase.SPEAKING -> 650
                    else -> 1800
                },
                easing = FastOutSlowInEasing
            ),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse"
    )

    val primaryColor = when (phase) {
        DialoguePhase.LISTENING -> MaterialTheme.colorScheme.secondary
        DialoguePhase.SPEAKING, DialoguePhase.WAITING_DELAY -> MaterialTheme.colorScheme.primary
        DialoguePhase.BROWSING_APP -> MaterialTheme.colorScheme.tertiary
        DialoguePhase.DONE -> EmeraldReady
        DialoguePhase.ERROR -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.primary.copy(alpha = 0.8f)
    }

    val surfaceDiscColor = MaterialTheme.colorScheme.surfaceContainerHigh
    val cd = stringResource(R.string.cd_waveform)
    Box(
        modifier = modifier
            .size(orbSize)
            .semantics { contentDescription = cd },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(orbSize)) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val baseRadius = size.minDimension * 0.34f

            // Ambient radial glow
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        primaryColor.copy(alpha = 0.28f),
                        primaryColor.copy(alpha = 0.06f),
                        Color.Transparent
                    ),
                    center = center,
                    radius = size.minDimension * 0.52f * pulse
                ),
                radius = size.minDimension * 0.52f * pulse,
                center = center
            )

            // Outer ring
            drawCircle(
                color = primaryColor.copy(alpha = 0.32f),
                radius = baseRadius * 1.18f * pulse,
                center = center,
                style = Stroke(width = 2.dp.toPx())
            )

            // Spinning sweep arc when browsing an external MediaBrowserService
            if (phase == DialoguePhase.BROWSING_APP || phase == DialoguePhase.WAITING_DELAY) {
                val startAngle = (wavePhase * 180f / PI).toFloat()
                drawArc(
                    color = primaryColor,
                    startAngle = startAngle,
                    sweepAngle = 110f,
                    useCenter = false,
                    topLeft = Offset(center.x - baseRadius * 1.18f, center.y - baseRadius * 1.18f),
                    size = Size(baseRadius * 2.36f, baseRadius * 2.36f),
                    style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round)
                )
            }

            // Inner Material You surface disc
            drawCircle(
                color = surfaceDiscColor,
                radius = baseRadius,
                center = center
            )
            drawCircle(
                color = primaryColor.copy(alpha = 0.55f),
                radius = baseRadius,
                center = center,
                style = Stroke(width = 2.5.dp.toPx())
            )

            // Soundwave bars inside the disc
            val barCount = 7
            val totalWidth = baseRadius * 1.25f
            val step = totalWidth / barCount
            val barWidth = step * 0.52f
            val startX = center.x - (totalWidth - step) / 2f

            for (i in 0 until barCount) {
                val norm = (i - (barCount - 1) / 2f) / ((barCount - 1) / 2f)
                val envelope = 1f - (norm * norm * 0.55f)
                val amp = when (phase) {
                    DialoguePhase.SPEAKING -> 0.35f + 0.65f * ((sin(wavePhase * 2f + i * 0.9f) + 1f) / 2f)
                    DialoguePhase.LISTENING -> 0.25f + 0.55f * ((sin(wavePhase + i * 0.7f) + 1f) / 2f)
                    DialoguePhase.DONE -> 0.55f
                    DialoguePhase.ERROR -> 0.22f
                    else -> 0.28f + 0.14f * ((sin(wavePhase + i * 0.6f) + 1f) / 2f)
                }
                val barHeight = (baseRadius * 1.05f * envelope * amp).coerceAtLeast(10.dp.toPx())
                val x = startX + i * step - barWidth / 2f
                val y = center.y - barHeight / 2f
                drawRoundRect(
                    color = primaryColor,
                    topLeft = Offset(x, y),
                    size = Size(barWidth, barHeight),
                    cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
                )
            }
        }
    }
}

/**
 * Full-width playback controls card shown on the Drive screen after the user selects media.
 */
@Composable
fun NowPlayingControlsCard(
    playback: ActivePlaybackState,
    onTogglePlayPause: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onSeekBack: () -> Unit,
    onSeekForward: () -> Unit,
    onOpenApp: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accent = playback.category.accentColor()
    val isMusic = playback.category == MediaCategory.MUSIC

    Card(
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(24.dp)),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                CategoryIconBadge(category = playback.category, size = 48.dp, iconSize = 24.dp)
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = playback.title.ifBlank { playback.appLabel },
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = playback.subtitle.ifBlank { playback.appLabel },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                StatusPill(
                    label = when {
                        playback.isBuffering -> "Loading"
                        playback.isPlaying -> "Playing"
                        else -> "Paused"
                    },
                    dotColor = if (playback.isPlaying) EmeraldReady else MaterialTheme.colorScheme.primary
                )
            }

            // Transport Controls (skip tracks for music, -10s/+30s for podcasts & audiobooks)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                IconButton(
                    onClick = if (isMusic) onSkipPrevious else onSeekBack,
                    modifier = Modifier.testTag("player_prev_button")
                ) {
                    Icon(
                        imageVector = if (isMusic) Icons.Rounded.SkipPrevious else Icons.Rounded.Replay10,
                        contentDescription = if (isMusic) "Previous track" else "Rewind 10 seconds",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(30.dp)
                    )
                }

                FilledIconButton(
                    onClick = onTogglePlayPause,
                    modifier = Modifier
                        .size(64.dp)
                        .testTag("player_play_pause_button"),
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = accent,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    )
                ) {
                    Icon(
                        imageVector = if (playback.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (playback.isPlaying) "Pause" else "Play",
                        modifier = Modifier.size(34.dp)
                    )
                }

                IconButton(
                    onClick = if (isMusic) onSkipNext else onSeekForward,
                    modifier = Modifier.testTag("player_next_button")
                ) {
                    Icon(
                        imageVector = if (isMusic) Icons.Rounded.SkipNext else Icons.Rounded.Forward30,
                        contentDescription = if (isMusic) "Next track" else "Forward 30 seconds",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(30.dp)
                    )
                }
            }

            OutlinedButton(
                onClick = onOpenApp,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("player_open_app_button"),
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.OpenInNew,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.size(8.dp))
                Text("Open ${playback.appLabel.ifBlank { "Media App" }}")
            }
        }
    }
}

/**
 * Compact Now Playing mini-player docked above the navigation bar on main screens.
 */
@Composable
fun NowPlayingMiniBar(
    playback: ActivePlaybackState,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onOpenApp: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(18.dp))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp))
            .clickable(onClick = onOpenApp)
            .testTag("mini_player_bar"),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 4.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            CategoryIconBadge(category = playback.category, size = 40.dp, iconSize = 20.dp)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = playback.title.ifBlank { playback.appLabel },
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = playback.appLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(
                onClick = onTogglePlayPause,
                modifier = Modifier.testTag("mini_player_play_pause")
            ) {
                Icon(
                    imageVector = if (playback.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (playback.isPlaying) "Pause" else "Play",
                    tint = MaterialTheme.colorScheme.primary
                )
            }
            IconButton(
                onClick = onSkipNext,
                modifier = Modifier.testTag("mini_player_next")
            ) {
                Icon(
                    imageVector = Icons.Rounded.SkipNext,
                    contentDescription = "Skip next",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("mini_player_dismiss")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Dismiss player controls",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}
