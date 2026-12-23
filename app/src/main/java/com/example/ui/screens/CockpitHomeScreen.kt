package com.example.ui.screens

import androidx.compose.foundation.Image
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.BluetoothConnected
import androidx.compose.material.icons.rounded.BluetoothDisabled
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.SettingsBluetooth
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.DriveLogEntity
import com.example.data.model.DiscoveredMediaApp
import com.example.data.model.DriveCueSettings
import com.example.data.model.MediaCategory
import com.example.ui.components.CategoryIconBadge
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.theme.EmeraldReady
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun CockpitHomeScreen(
    settings: DriveCueSettings,
    discoveredApps: List<DiscoveredMediaApp>,
    recentLogs: List<DriveLogEntity>,
    hasBtPermission: Boolean,
    onToggleAutoTrigger: (Boolean) -> Unit,
    onStartDrivePrompt: (testMode: Boolean) -> Unit,
    onStartCategory: (MediaCategory) -> Unit,
    onTestVoice: () -> Unit,
    onOpenAppsTab: () -> Unit,
    onOpenSetupTab: () -> Unit,
    onClearLogs: () -> Unit,
    modifier: Modifier = Modifier
) {
    val installedMap = remember(discoveredApps) {
        discoveredApps.associateBy { it.packageName }
    }
    val selectedCarCount = settings.selectedCarAddresses.size
    val primaryCarName = settings.primaryCarDisplayName()

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // Top Brand Row
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.displaySmall,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = "Hands-free audio for your drive",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    StatusPill(
                        label = if (settings.autoTriggerEnabled) "Ready" else "Paused",
                        dotColor = if (settings.autoTriggerEnabled) EmeraldReady else MaterialTheme.colorScheme.outline
                    )
                }
            }

            // Hero Cockpit Card with generated twilight dash artwork
            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f), RoundedCornerShape(24.dp)),
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
                ) {
                    Box(modifier = Modifier.fillMaxWidth()) {
                        Image(
                            painter = painterResource(id = R.drawable.img_cockpit_hero_1798013996803),
                            contentDescription = stringResource(R.string.cd_cockpit_hero),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.matchParentSize()
                        )
                        Box(
                            modifier = Modifier
                                .matchParentSize()
                                .background(
                                    Brush.horizontalGradient(
                                        colors = listOf(
                                            Color(0xF00B0D10),
                                            Color(0xCC0B0D10),
                                            Color(0x550B0D10)
                                        )
                                    )
                                )
                        )
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(18.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                StatusPill(
                                    label = if (settings.autoTriggerEnabled) {
                                        stringResource(R.string.hero_status_active)
                                    } else {
                                        stringResource(R.string.hero_status_paused)
                                    },
                                    dotColor = if (settings.autoTriggerEnabled) MaterialTheme.colorScheme.primary else Color(0xFF94A3B8)
                                )
                                Switch(
                                    checked = settings.autoTriggerEnabled,
                                    onCheckedChange = onToggleAutoTrigger,
                                    modifier = Modifier.testTag("auto_trigger_switch")
                                )
                            }

                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = if (selectedCarCount > 0) {
                                            Icons.Rounded.BluetoothConnected
                                        } else {
                                            Icons.Rounded.BluetoothDisabled
                                        },
                                        contentDescription = null,
                                        tint = if (selectedCarCount > 0) {
                                            MaterialTheme.colorScheme.secondary
                                        } else {
                                            Color(0xFFCBD5E1)
                                        },
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = when {
                                            selectedCarCount == 1 -> primaryCarName ?: "1 car paired"
                                            selectedCarCount > 1 -> "$selectedCarCount car Bluetooth triggers"
                                            else -> "No car Bluetooth trigger selected"
                                        },
                                        style = MaterialTheme.typography.labelMedium,
                                        color = Color(0xFFE2E8F0)
                                    )
                                }
                                Text(
                                    text = if (selectedCarCount > 0) {
                                        "Ready for your next drive"
                                    } else {
                                        "Pair your car stereo to auto-launch"
                                    },
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = Color(0xFFF8FAFC)
                                )
                                Text(
                                    text = if (settings.showTestingTools) {
                                        "Delay ${settings.connectDelaySeconds}s · Cooldown ${settings.cooldownMinutes}m · Local TTS"
                                    } else {
                                        "${settings.musicSlot.appLabel} · ${settings.podcastSlot.appLabel} · ${settings.audiobookSlot.appLabel}"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color(0xFFCBD5E1)
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Button(
                                    onClick = { onStartDrivePrompt(false) },
                                    modifier = Modifier
                                        .weight(1.35f)
                                        .height(52.dp)
                                        .testTag("start_drive_button"),
                                    shape = RoundedCornerShape(16.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.primary,
                                        contentColor = MaterialTheme.colorScheme.onPrimary
                                    )
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Mic,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.size(8.dp))
                                    Text(
                                        text = stringResource(R.string.start_drive_session),
                                        style = MaterialTheme.typography.labelLarge,
                                        maxLines = 1
                                    )
                                }
                                if (settings.showTestingTools) {
                                    OutlinedButton(
                                        onClick = onTestVoice,
                                        modifier = Modifier
                                            .weight(0.9f)
                                            .height(52.dp)
                                            .testTag("test_voice_button"),
                                        shape = RoundedCornerShape(16.dp),
                                        colors = ButtonDefaults.outlinedButtonColors(
                                            contentColor = Color(0xFFF8FAFC),
                                            containerColor = Color(0x6612161C)
                                        )
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.RecordVoiceOver,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(Modifier.size(6.dp))
                                        Text(
                                            text = stringResource(R.string.test_voice_greeting),
                                            style = MaterialTheme.typography.labelLarge,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Car Bluetooth Setup Prompt (shown when not yet configured)
            if (selectedCarCount == 0 || !hasBtPermission) {
                item {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(
                                1.dp,
                                MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f),
                                RoundedCornerShape(20.dp)
                            )
                            .clickable(onClick = onOpenSetupTab)
                            .testTag("bt_setup_banner"),
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainer
                        )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Image(
                                painter = painterResource(id = R.drawable.img_bluetooth_car_1798013996070),
                                contentDescription = stringResource(R.string.cd_bluetooth_car),
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(width = 96.dp, height = 64.dp)
                                    .clip(RoundedCornerShape(12.dp))
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Text(
                                    text = if (!hasBtPermission) "Allow Bluetooth access" else "Select your car stereo",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = if (!hasBtPermission) {
                                        "Grant Bluetooth Connect to pick paired car devices."
                                    } else {
                                        "Choose which Bluetooth device triggers the TTS prompt."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary
                            )
                        }
                    }
                }
            }

            // Quick Media Sources section
            item {
                SectionHeader(
                    title = "Media Integrations",
                    subtitle = "Uses Android's MediaBrowserService (Android Auto protocol)",
                    trailing = {
                        TextButton(
                            onClick = onOpenAppsTab,
                            modifier = Modifier.testTag("manage_apps_button")
                        ) {
                            Text("Configure")
                        }
                    }
                )
            }

            items(MediaCategory.entries) { category ->
                val slot = settings.slotFor(category)
                val info = installedMap[slot.packageName]
                val isInstalled = info?.isInstalled == true
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(
                            1.dp,
                            MaterialTheme.colorScheme.outlineVariant,
                            RoundedCornerShape(18.dp)
                        )
                        .clickable {
                            if (isInstalled) onStartCategory(category) else onOpenAppsTab()
                        }
                        .testTag("slot_card_${category.name.lowercase()}"),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        CategoryIconBadge(category = category)
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = category.displayName,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "· ${slot.appLabel}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                text = slot.primaryFolderTitle?.let { "Pinned: $it" }
                                    ?: category.presetHints,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        StatusPill(
                            label = if (isInstalled) "Ready" else "Setup",
                            dotColor = if (isInstalled) EmeraldReady else MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            // Testing Dialogue Flow card (hidden unless enabled in Setup)
            if (settings.showTestingTools) {
                item {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .border(
                                1.dp,
                                MaterialTheme.colorScheme.outlineVariant,
                                RoundedCornerShape(18.dp)
                            )
                            .clickable { onStartDrivePrompt(true) }
                            .testTag("preview_dialogue_button"),
                        color = MaterialTheme.colorScheme.surfaceContainerLow
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.GraphicEq,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(22.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Preview Voice Dialogue Flow",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Rehearse your selected TTS voice & choices in Test Mode",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Recent Drive History (persisted in Room)
            val visibleLogs = if (settings.showTestingTools) recentLogs else recentLogs.filterNot { it.isTestMode }
            item {
                SectionHeader(
                    title = "Recent Drives",
                    subtitle = "Your latest picks",
                    trailing = if (visibleLogs.isNotEmpty()) {
                        {
                            TextButton(onClick = onClearLogs) {
                                Text("Clear")
                            }
                        }
                    } else null
                )
            }

            if (visibleLogs.isEmpty()) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                        )
                    ) {
                        Row(
                            modifier = Modifier.padding(18.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.History,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Column {
                                Text(
                                    text = "No drive sessions yet",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Selections made during Bluetooth triggers or manual prompts appear here.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            } else {
                items(visibleLogs.take(6), key = { it.id }) { log ->
                    val timeStr = remember(log.timestampMs) {
                        SimpleDateFormat("MMM d · h:mm a", Locale.getDefault()).format(Date(log.timestampMs))
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainer)
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = if (log.wasSuccessful) Icons.Rounded.CheckCircle else Icons.Rounded.SettingsBluetooth,
                            contentDescription = null,
                            tint = if (log.wasSuccessful) EmeraldReady else MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(20.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = log.chosenTitle,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${log.appLabel} · ${log.triggerSource}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            if (log.isTestMode) {
                                Text(
                                    text = "TEST",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                            }
                            Text(
                                text = timeStr,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(16.dp)) }
        }
    }
}
