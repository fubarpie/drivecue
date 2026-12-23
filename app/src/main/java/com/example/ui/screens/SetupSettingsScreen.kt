package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.BuildConfig
import com.example.data.model.DriveCueSettings
import com.example.data.model.PairedBluetoothDevice
import com.example.data.model.TtsEngineInfo
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.theme.EmeraldReady
import kotlin.math.roundToInt

@Composable
fun SetupSettingsScreen(
    settings: DriveCueSettings,
    pairedDevices: List<PairedBluetoothDevice>,
    hasBtPermission: Boolean,
    ttsEngines: List<TtsEngineInfo>,
    onPermissionsUpdated: () -> Unit,
    onRefreshDevices: () -> Unit,
    onToggleAutoTrigger: (Boolean) -> Unit,
    onToggleCarDevice: (PairedBluetoothDevice) -> Unit,
    onRenameCarDevice: (PairedBluetoothDevice, String) -> Unit,
    onSetConnectDelay: (Int) -> Unit,
    onSetCooldownMinutes: (Int) -> Unit,
    onSetTtsEngine: (String) -> Unit,
    onSetSpeechRate: (Float) -> Unit,
    onSetPitch: (Float) -> Unit,
    onSetDuckAudio: (Boolean) -> Unit,
    onSetMaxItems: (Int) -> Unit,
    onSetPreferOffline: (Boolean) -> Unit,
    onSetOpenMediaAppAfterChoice: (Boolean) -> Unit,
    onSetUseDynamicColor: (Boolean) -> Unit,
    onSetForceDarkCockpit: (Boolean) -> Unit,
    onSetShowTestingTools: (Boolean) -> Unit,
    onTestVoice: () -> Unit,
    onPreviewDialogueFlow: () -> Unit,
    onOpenTtsSettings: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    var renameTarget by remember { mutableStateOf<PairedBluetoothDevice?>(null) }
    var renameDraft by remember { mutableStateOf("") }

    var micGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var notifGranted by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val btLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { onPermissionsUpdated() }

    val micLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> micGranted = granted }

    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> notifGranted = granted }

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
            item {
                Column {
                    Text(
                        text = "Setup",
                        style = MaterialTheme.typography.displaySmall,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "Bluetooth car triggers, system TTS voice, and battery preferences.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Permissions Strip
            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(20.dp)),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("Permissions", style = MaterialTheme.typography.titleMedium)
                        PermissionRow(
                            icon = Icons.Rounded.Bluetooth,
                            title = "Bluetooth Connect",
                            subtitle = "Detect your paired car stereo",
                            granted = hasBtPermission,
                            onRequest = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                    btLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
                                }
                            },
                            testTag = "grant_bt_button"
                        )
                        PermissionRow(
                            icon = Icons.Rounded.Mic,
                            title = "Microphone",
                            subtitle = "Hear your spoken choice hands-free",
                            granted = micGranted,
                            onRequest = { micLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                            testTag = "grant_mic_button"
                        )
                        PermissionRow(
                            icon = Icons.Rounded.Notifications,
                            title = "Notifications",
                            subtitle = "Prompt banner when car BT connects",
                            granted = notifGranted,
                            onRequest = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                            },
                            testTag = "grant_notif_button"
                        )
                    }
                }
            }

            // Bluetooth Car Trigger section
            item {
                SectionHeader(
                    title = "Car Bluetooth Devices",
                    subtitle = "Only selected devices launch the voice prompt",
                    trailing = {
                        IconButton(onClick = onRefreshDevices) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "Refresh paired devices")
                        }
                    }
                )
            }

            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(20.dp)),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Auto-prompt on connect", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "Event-driven listener · 0% idle battery",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = settings.autoTriggerEnabled,
                                onCheckedChange = onToggleAutoTrigger
                            )
                        }

                        if (!hasBtPermission) {
                            Text(
                                text = "Grant Bluetooth Connect above to view your paired devices.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else if (pairedDevices.isEmpty()) {
                            Text(
                                text = "No paired Bluetooth devices found. Pair your car stereo in Android Bluetooth settings first.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            pairedDevices.forEach { device ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                        .clickable { onToggleCarDevice(device) }
                                        .padding(horizontal = 12.dp, vertical = 10.dp)
                                        .testTag("bt_device_${device.address}"),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = if (device.isLikelyCarAudio) {
                                            Icons.Rounded.DirectionsCar
                                        } else {
                                            Icons.Rounded.Bluetooth
                                        },
                                        contentDescription = null,
                                        tint = if (device.isSelectedTrigger) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        }
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = device.effectiveName,
                                            style = MaterialTheme.typography.titleSmall
                                        )
                                        Text(
                                            text = if (!device.alias.isNullOrBlank()) {
                                                "System: ${device.name}"
                                            } else {
                                                device.address
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            renameTarget = device
                                            renameDraft = device.alias ?: device.name
                                        },
                                        modifier = Modifier.testTag("rename_bt_${device.address}")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Edit,
                                            contentDescription = "Rename ${device.effectiveName} for TTS",
                                            tint = MaterialTheme.colorScheme.secondary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                    Checkbox(
                                        checked = device.isSelectedTrigger,
                                        onCheckedChange = { onToggleCarDevice(device) }
                                    )
                                }
                            }
                        }

                        // Delay & Cooldown Sliders
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Pairing wait delay", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "${settings.connectDelaySeconds}s",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            Slider(
                                value = settings.connectDelaySeconds.toFloat(),
                                onValueChange = { onSetConnectDelay(it.roundToInt()) },
                                valueRange = 0f..10f,
                                steps = 9
                            )
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Re-trigger cooldown", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "${settings.cooldownMinutes} min",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            Slider(
                                value = settings.cooldownMinutes.toFloat(),
                                onValueChange = { onSetCooldownMinutes(it.roundToInt()) },
                                valueRange = 1f..30f
                            )
                        }
                    }
                }
            }

            // Voice & System TTS section
            item {
                SectionHeader(
                    title = "Voice & System TTS",
                    subtitle = "Choose which installed TTS app speaks your prompts"
                )
            }

            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(20.dp)),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // System Default Option
                        TtsOptionRow(
                            label = "System Default TTS",
                            pkg = "Follows Android Text-to-Speech setting",
                            selected = settings.ttsEnginePackage.isBlank(),
                            onClick = { onSetTtsEngine("") }
                        )
                        ttsEngines.forEach { engine ->
                            TtsOptionRow(
                                label = engine.label,
                                pkg = engine.packageName,
                                selected = settings.ttsEnginePackage == engine.packageName,
                                onClick = { onSetTtsEngine(engine.packageName) }
                            )
                        }

                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Speech rate", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "%.2fx".format(settings.ttsSpeechRate),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            Slider(
                                value = settings.ttsSpeechRate,
                                onValueChange = onSetSpeechRate,
                                valueRange = 0.75f..1.5f
                            )
                        }

                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Voice pitch", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "%.2fx".format(settings.ttsPitch),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            Slider(
                                value = settings.ttsPitch,
                                onValueChange = onSetPitch,
                                valueRange = 0.75f..1.4f
                            )
                        }

                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Items read per batch", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "${settings.maxSpokenItems} items",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            Slider(
                                value = settings.maxSpokenItems.toFloat(),
                                onValueChange = { onSetMaxItems(it.roundToInt()) },
                                valueRange = 2f..6f,
                                steps = 3
                            )
                        }

                        ToggleRow(
                            title = "Pause active media during selection",
                            subtitle = "Silence music or podcasts until you pick your next listen",
                            checked = settings.duckAudioDuringSpeech,
                            onCheckedChange = onSetDuckAudio
                        )

                        ToggleRow(
                            title = "Open media app after selection",
                            subtitle = "Switch straight to Plexamp, AntennaPod, or Absorb when playback starts",
                            checked = settings.openMediaAppAfterChoice,
                            onCheckedChange = onSetOpenMediaAppAfterChoice
                        )

                        ToggleRow(
                            title = "Prefer offline speech recognition",
                            subtitle = "Process spoken answers locally when packs exist",
                            checked = settings.preferOfflineSpeech,
                            onCheckedChange = onSetPreferOffline
                        )

                        OutlinedButton(
                            onClick = onOpenTtsSettings,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.size(6.dp))
                            Text("System TTS Settings")
                        }
                    }
                }
            }

            // Appearance (Material You & Dark Mode)
            item {
                SectionHeader(
                    title = "Appearance",
                    subtitle = "Match your phone's Material You wallpaper colors"
                )
            }

            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(20.dp)),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(Icons.Rounded.Palette, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Material You colors", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                        "Adapt accents and surfaces to your wallpaper palette"
                                    } else {
                                        "Uses curated DriveCue palette on Android 11 and below"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = settings.useDynamicColor,
                                onCheckedChange = onSetUseDynamicColor,
                                modifier = Modifier.testTag("toggle_dynamic_color")
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(Icons.Rounded.DarkMode, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Always dark cockpit", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "Force dark mode for low-glare night driving",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = settings.forceDarkCockpit,
                                onCheckedChange = onSetForceDarkCockpit,
                                modifier = Modifier.testTag("toggle_dark_cockpit")
                            )
                        }
                    }
                }
            }

            // Battery & Testing Tools
            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(20.dp)),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.BatteryChargingFull,
                                contentDescription = null,
                                tint = EmeraldReady
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Minimal Battery Use", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "Sleeps completely until Android fires a Bluetooth connect event.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        OutlinedButton(
                            onClick = onOpenBatterySettings,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("Battery Optimization Settings")
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(Icons.Rounded.Science, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Testing tools", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "Show voice preview, dialogue test mode, and diagnostics",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = settings.showTestingTools,
                                onCheckedChange = onSetShowTestingTools,
                                modifier = Modifier.testTag("toggle_testing_tools")
                            )
                        }

                        if (settings.showTestingTools) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Button(
                                    onClick = onTestVoice,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("settings_test_tts_button"),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Icon(Icons.Rounded.RecordVoiceOver, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.size(6.dp))
                                    Text("Test Voice", maxLines = 1)
                                }
                                OutlinedButton(
                                    onClick = onPreviewDialogueFlow,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("settings_preview_dialogue_button"),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Icon(Icons.Rounded.GraphicEq, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.size(6.dp))
                                    Text("Dialogue Test", maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }

            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp, bottom = 20.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "DriveCue v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                        modifier = Modifier.testTag("app_version_label")
                    )
                }
            }
        }
    }

    renameTarget?.let { target ->
        val previewName = renameDraft.trim().ifBlank { target.name }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Rename for Voice Prompts") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "DriveCue will say \"Connected to $previewName\" when this Bluetooth device connects.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = renameDraft,
                        onValueChange = { renameDraft = it.take(40) },
                        label = { Text("Car nickname") },
                        placeholder = { Text(target.name) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("rename_bt_input")
                    )
                    if (!target.alias.isNullOrBlank()) {
                        Text(
                            text = "System Bluetooth name: ${target.name}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onRenameCarDevice(target, renameDraft)
                        renameTarget = null
                    },
                    modifier = Modifier.testTag("rename_bt_save")
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        if (!target.alias.isNullOrBlank()) {
                            onRenameCarDevice(target, "")
                        }
                        renameTarget = null
                    },
                    modifier = Modifier.testTag("rename_bt_cancel_or_reset")
                ) {
                    Text(if (!target.alias.isNullOrBlank()) "Reset" else "Cancel")
                }
            }
        )
    }
}

@Composable
private fun PermissionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    granted: Boolean,
    onRequest: () -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = if (granted) Icons.Rounded.CheckCircle else icon,
            contentDescription = null,
            tint = if (granted) EmeraldReady else MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(22.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (granted) {
            StatusPill(label = "Allowed", dotColor = EmeraldReady)
        } else {
            OutlinedButton(
                onClick = onRequest,
                modifier = Modifier
                    .height(48.dp)
                    .testTag(testTag),
                shape = RoundedCornerShape(10.dp)
            ) {
                Text("Allow")
            }
        }
    }
}

@Composable
private fun TtsOptionRow(
    label: String,
    pkg: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(
                if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                else MaterialTheme.colorScheme.surfaceContainerHigh
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Column(modifier = Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.titleSmall)
            Text(pkg, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
