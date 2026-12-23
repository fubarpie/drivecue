package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Subscriptions
import androidx.compose.material.icons.rounded.Update
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.ActivePlaybackState
import com.example.data.model.BrowseMediaItem
import com.example.data.model.DialoguePhase
import com.example.data.model.DriveCueSettings
import com.example.data.model.DriveSessionState
import com.example.data.model.MediaCategory
import com.example.media.PodcastBrowseMode
import com.example.ui.components.AnimatedVoiceOrb
import com.example.ui.components.CategoryIconBadge
import com.example.ui.components.NowPlayingControlsCard
import com.example.ui.components.StatusPill
import com.example.ui.components.accentColor
import com.example.ui.theme.EmeraldReady

@Composable
fun DriveSessionScreen(
    state: DriveSessionState,
    settings: DriveCueSettings,
    playback: ActivePlaybackState,
    onStartSession: (testMode: Boolean) -> Unit,
    onToggleTestMode: (Boolean) -> Unit,
    onSelectCategory: (MediaCategory) -> Unit,
    onSelectPodcastMode: (PodcastBrowseMode) -> Unit,
    onSelectItem: (BrowseMediaItem) -> Unit,
    onShowMoreOptions: () -> Unit,
    onListenNow: () -> Unit,
    onRepeatPrompt: () -> Unit,
    onGoBackToCategories: () -> Unit,
    onCancelAndClose: () -> Unit,
    onOpenAppsTab: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onSeekBack: () -> Unit,
    onSeekForward: () -> Unit,
    onOpenMediaApp: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler { onCancelAndClose() }

    val phaseLabel = when (state.phase) {
        DialoguePhase.IDLE -> "Ready"
        DialoguePhase.WAITING_DELAY -> "Waiting for car audio"
        DialoguePhase.SPEAKING -> "Speaking"
        DialoguePhase.LISTENING -> "Listening"
        DialoguePhase.BROWSING_APP -> "Browsing ${state.activeAppName ?: "app"}"
        DialoguePhase.AWAITING_CATEGORY -> "Choose category"
        DialoguePhase.AWAITING_PODCAST_MODE -> "Podcast mode"
        DialoguePhase.AWAITING_ITEM_CHOICE -> "Choose item"
        DialoguePhase.STARTING_PLAYBACK -> "Launching"
        DialoguePhase.DONE -> "Playing"
        DialoguePhase.ERROR -> "Needs setup"
    }

    val phaseColor = when (state.phase) {
        DialoguePhase.LISTENING -> MaterialTheme.colorScheme.secondary
        DialoguePhase.SPEAKING, DialoguePhase.WAITING_DELAY -> MaterialTheme.colorScheme.primary
        DialoguePhase.BROWSING_APP -> MaterialTheme.colorScheme.tertiary
        DialoguePhase.DONE -> EmeraldReady
        DialoguePhase.ERROR -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.primary
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Top cockpit header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 680.dp)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(
                onClick = onCancelAndClose,
                modifier = Modifier.testTag("drive_close_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.cd_cancel_session),
                    tint = MaterialTheme.colorScheme.onBackground
                )
            }
            StatusPill(
                label = phaseLabel,
                dotColor = phaseColor
            )
            if (settings.showTestingTools) {
                FilterChip(
                    selected = state.isTestDialogueMode,
                    onClick = { onToggleTestMode(!state.isTestDialogueMode) },
                    label = {
                        Text(
                            text = "Test",
                            style = MaterialTheme.typography.labelSmall
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Science,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    modifier = Modifier.testTag("toggle_test_mode_chip")
                )
            } else {
                Spacer(Modifier.size(48.dp))
            }
        }

        // Scrollable driver-safe main stage
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .widthIn(max = 680.dp),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (settings.showTestingTools && state.isTestDialogueMode) {
                item {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Dialogue Test Mode — uses your real system TTS voice with sample labels to preview the conversation without starting real playback.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }

            item {
                AnimatedVoiceOrb(
                    phase = state.phase,
                    orbSize = 160.dp
                )
            }

            item {
                AnimatedContent(
                    targetState = state.promptText.ifBlank {
                        "Tap Start Voice Prompt to hear your drive greeting, or pick a category below."
                    },
                    label = "prompt_text"
                ) { text ->
                    Text(
                        text = text,
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onBackground,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp)
                    )
                }
            }

            if (state.lastHeardText.isNotBlank() || state.statusDetail.isNotBlank()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh
                    ) {
                        Text(
                            text = if (state.lastHeardText.isNotBlank()) {
                                "Heard: \"${state.lastHeardText}\""
                            } else {
                                state.statusDetail
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Dynamic choice surface per dialogue phase
            when (state.phase) {
                DialoguePhase.IDLE,
                DialoguePhase.AWAITING_CATEGORY,
                DialoguePhase.SPEAKING,
                DialoguePhase.LISTENING,
                DialoguePhase.WAITING_DELAY -> {
                    if (state.currentOptions.isNotEmpty() && state.selectedCategory != null) {
                        itemsIndexed(state.currentOptions) { index, item ->
                            LargeChoiceRow(
                                number = index + 1,
                                title = item.title,
                                subtitle = item.subtitle,
                                isBrowsable = item.isBrowsable && (!item.isPlayable || state.selectedCategory == MediaCategory.PODCASTS),
                                isRemembered = item.isRemembered,
                                accent = state.selectedCategory.accentColor(),
                                onClick = { onSelectItem(item) },
                                modifier = Modifier.testTag("option_row_${index + 1}")
                            )
                        }
                    } else if (state.phase == DialoguePhase.IDLE) {
                        item {
                            Button(
                                onClick = { onStartSession(state.isTestDialogueMode) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(60.dp)
                                    .testTag("drive_begin_button"),
                                shape = RoundedCornerShape(18.dp)
                            ) {
                                Icon(Icons.Rounded.Mic, contentDescription = null)
                                Spacer(Modifier.size(10.dp))
                                Text(
                                    text = "Begin Spoken Prompt",
                                    style = MaterialTheme.typography.titleMedium
                                )
                            }
                        }
                        itemsIndexed(MediaCategory.entries) { _, cat ->
                            val slot = settings.slotFor(cat)
                            LargeCategoryButton(
                                category = cat,
                                appLabel = slot.appLabel,
                                onClick = { onSelectCategory(cat) }
                            )
                        }
                    } else if (state.selectedCategory == MediaCategory.PODCASTS &&
                        state.currentOptions.isEmpty()
                    ) {
                        item {
                            PodcastModeButtons(onSelectPodcastMode = onSelectPodcastMode)
                        }
                    } else {
                        itemsIndexed(MediaCategory.entries) { _, cat ->
                            val slot = settings.slotFor(cat)
                            LargeCategoryButton(
                                category = cat,
                                appLabel = slot.appLabel,
                                onClick = { onSelectCategory(cat) }
                            )
                        }
                    }
                }

                DialoguePhase.AWAITING_PODCAST_MODE -> {
                    item {
                        PodcastModeButtons(onSelectPodcastMode = onSelectPodcastMode)
                    }
                }

                DialoguePhase.AWAITING_ITEM_CHOICE -> {
                    itemsIndexed(state.currentOptions) { index, item ->
                        LargeChoiceRow(
                            number = index + 1,
                            title = item.title,
                            subtitle = item.subtitle,
                            isBrowsable = item.isBrowsable && (!item.isPlayable || state.selectedCategory == MediaCategory.PODCASTS),
                            isRemembered = item.isRemembered,
                            accent = state.selectedCategory?.accentColor()
                                ?: MaterialTheme.colorScheme.primary,
                            onClick = { onSelectItem(item) },
                            modifier = Modifier.testTag("option_row_${index + 1}")
                        )
                    }
                    if (state.hasMoreOptions) {
                        item {
                            OutlinedButton(
                                onClick = onShowMoreOptions,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(54.dp)
                                    .testTag("more_options_button"),
                                shape = RoundedCornerShape(16.dp)
                            ) {
                                Text("Read More Options")
                            }
                        }
                    }
                }

                DialoguePhase.DONE -> {
                    if (playback.isConnected && !state.isTestDialogueMode) {
                        item {
                            NowPlayingControlsCard(
                                playback = playback,
                                onTogglePlayPause = onTogglePlayPause,
                                onSkipPrevious = onSkipPrevious,
                                onSkipNext = onSkipNext,
                                onSeekBack = onSeekBack,
                                onSeekForward = onSeekForward,
                                onOpenApp = onOpenMediaApp
                            )
                        }
                        item {
                            OutlinedButton(
                                onClick = { onStartSession(false) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Text("Choose Something Else")
                            }
                        }
                    } else {
                        item {
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(20.dp),
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                                )
                            ) {
                                Column(
                                    modifier = Modifier.padding(20.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text(
                                        text = state.launchedItemTitle ?: "Playback Started",
                                        style = MaterialTheme.typography.titleLarge,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        textAlign = TextAlign.Center
                                    )
                                    Text(
                                        text = state.activeAppName ?: "",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    Button(
                                        onClick = { onStartSession(state.isTestDialogueMode) },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(52.dp),
                                        shape = RoundedCornerShape(14.dp)
                                    ) {
                                        Text("Choose Something Else")
                                    }
                                }
                            }
                        }
                    }
                }

                DialoguePhase.ERROR -> {
                    item {
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(
                                    1.dp,
                                    MaterialTheme.colorScheme.error.copy(alpha = 0.4f),
                                    RoundedCornerShape(20.dp)
                                ),
                            shape = RoundedCornerShape(20.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f)
                            )
                        ) {
                            Column(
                                modifier = Modifier.padding(20.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = state.errorMessage ?: "Media app isn't available.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    textAlign = TextAlign.Center
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = onOpenAppsTab,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(50.dp),
                                        shape = RoundedCornerShape(14.dp)
                                    ) {
                                        Text("Apps Setup")
                                    }
                                    Button(
                                        onClick = {
                                            if (settings.showTestingTools) onStartSession(true)
                                            else onStartSession(false)
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(50.dp),
                                        shape = RoundedCornerShape(14.dp)
                                    ) {
                                        Text(if (settings.showTestingTools) "Test Voice" else "Try Again")
                                    }
                                }
                            }
                        }
                    }
                }

                DialoguePhase.BROWSING_APP,
                DialoguePhase.STARTING_PLAYBACK -> {
                    item {
                        Text(
                            text = state.statusDetail,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            item { Spacer(Modifier.height(12.dp)) }
        }

        // Bottom driver-safe transport dock
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainer,
            tonalElevation = 4.dp,
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 680.dp)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                DockActionButton(
                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                    label = "Categories",
                    onClick = onGoBackToCategories,
                    testTag = "dock_categories_button"
                )
                DockActionButton(
                    icon = Icons.Rounded.Replay,
                    label = "Repeat",
                    onClick = onRepeatPrompt,
                    testTag = "dock_repeat_button"
                )
                // Primary Mic Trigger
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(
                            if (state.phase == DialoguePhase.LISTENING) {
                                MaterialTheme.colorScheme.secondary
                            } else {
                                MaterialTheme.colorScheme.primary
                            }
                        )
                        .clickable(onClick = onListenNow)
                        .testTag("dock_mic_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Mic,
                        contentDescription = stringResource(R.string.cd_listen_now),
                        tint = if (state.phase == DialoguePhase.LISTENING) {
                            MaterialTheme.colorScheme.onSecondary
                        } else {
                            MaterialTheme.colorScheme.onPrimary
                        },
                        modifier = Modifier.size(30.dp)
                    )
                }
                DockActionButton(
                    icon = Icons.Rounded.Close,
                    label = "End",
                    onClick = onCancelAndClose,
                    testTag = "dock_end_button"
                )
            }
        }
    }
}

@Composable
private fun LargeCategoryButton(
    category: MediaCategory,
    appLabel: String,
    onClick: () -> Unit
) {
    val accent = category.accentColor()
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .height(74.dp)
            .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .testTag("drive_category_${category.name.lowercase()}"),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            CategoryIconBadge(category = category, size = 48.dp, iconSize = 24.dp)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = category.displayName,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = appLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(26.dp)
            )
        }
    }
}

@Composable
private fun PodcastModeButtons(
    onSelectPodcastMode: (PodcastBrowseMode) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PodcastModeCard(
            icon = Icons.Rounded.QueueMusic,
            title = "Resume Queue",
            subtitle = "Continue your current podcast right away",
            onClick = { onSelectPodcastMode(PodcastBrowseMode.RESUME_QUEUE) },
            testTag = "podcast_mode_resume"
        )
        PodcastModeCard(
            icon = Icons.Rounded.Update,
            title = "Recent Episodes",
            subtitle = "Read aloud the latest downloaded or inbox episodes",
            onClick = { onSelectPodcastMode(PodcastBrowseMode.RECENT_EPISODES) },
            testTag = "podcast_mode_recent"
        )
        PodcastModeCard(
            icon = Icons.Rounded.Subscriptions,
            title = "Pick a Show",
            subtitle = "Choose a podcast to hear its recent episodes",
            onClick = { onSelectPodcastMode(PodcastBrowseMode.SHOWS) },
            testTag = "podcast_mode_shows"
        )
    }
}

@Composable
private fun PodcastModeCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    testTag: String
) {
    val accent = MaterialTheme.colorScheme.secondary
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .testTag(testTag),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(accent.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(24.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = accent)
        }
    }
}

@Composable
private fun LargeChoiceRow(
    number: Int,
    title: String,
    subtitle: String?,
    isBrowsable: Boolean,
    isRemembered: Boolean = false,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .border(
                1.dp,
                if (isRemembered) accent.copy(alpha = 0.65f) else MaterialTheme.colorScheme.outline,
                RoundedCornerShape(18.dp)
            )
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(accent.copy(alpha = 0.18f))
                    .border(1.dp, accent.copy(alpha = 0.45f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = number.toString(),
                    style = MaterialTheme.typography.titleMedium,
                    color = accent
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                val subText = when {
                    isRemembered && !subtitle.isNullOrBlank() -> "★ $subtitle"
                    isRemembered -> "★ Frequent pick"
                    else -> subtitle
                }
                if (!subText.isNullOrBlank()) {
                    Text(
                        text = subText,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isRemembered) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Icon(
                imageVector = if (isBrowsable) Icons.Rounded.FolderOpen else Icons.Rounded.PlayArrow,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(24.dp)
            )
        }
    }
}

@Composable
private fun DockActionButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    testTag: String
) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .widthIn(min = 56.dp)
            .padding(horizontal = 10.dp, vertical = 8.dp)
            .testTag(testTag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(24.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
