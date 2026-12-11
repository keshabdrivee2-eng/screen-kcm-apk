package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoDelete
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.AudioSourceMode
import com.example.model.RecordingConfig
import com.example.model.RecordingPhase
import com.example.model.VideoQualityProfile
import com.example.ui.components.CaptureDialCard
import com.example.ui.components.RenderStatusBanner

@Composable
fun CaptureStudioScreen(
    config: RecordingConfig,
    phase: RecordingPhase,
    savedCount: Int,
    onStartRecordingClick: () -> Unit,
    onStopAndRenderClick: () -> Unit,
    onSelectDurationMinutes: (Int) -> Unit,
    onSelectAudioSource: (AudioSourceMode) -> Unit,
    onSelectVideoQuality: (VideoQualityProfile) -> Unit,
    onToggleAutoCleanup: (Boolean) -> Unit,
    onOpenLibrary: () -> Unit,
    onDismissStatusBanner: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isBusy = phase is RecordingPhase.Recording || phase is RecordingPhase.Rendering
    val isRecording = phase is RecordingPhase.Recording
    val isRendering = phase is RecordingPhase.Rendering

    var showCustomTimerDialog by remember { mutableStateOf(false) }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Studio Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = stringResource(R.string.studio_title),
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = stringResource(R.string.studio_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Text(
                        text = if (savedCount == 1) "1 MP4" else "$savedCount MP4s",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }

            // Hero Countdown Dial + Live Telemetry
            CaptureDialCard(
                config = config,
                phase = phase
            )

            // Rendering Progress / Completed / Error Banner
            RenderStatusBanner(
                phase = phase,
                onOpenLibrary = onOpenLibrary,
                onDismiss = onDismissStatusBanner
            )

            // Primary Transport CTA
            when {
                isRecording -> {
                    Button(
                        onClick = onStopAndRenderClick,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(58.dp)
                            .testTag("stop_render_button"),
                        shape = MaterialTheme.shapes.large,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.onSurface,
                            contentColor = MaterialTheme.colorScheme.surface
                        ),
                        contentPadding = PaddingValues(horizontal = 24.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Stop,
                            contentDescription = stringResource(R.string.cd_stop_button),
                            modifier = Modifier.size(24.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = stringResource(R.string.action_stop_and_render),
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                }

                isRendering -> {
                    Button(
                        onClick = {},
                        enabled = false,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(58.dp)
                            .testTag("rendering_busy_button"),
                        shape = MaterialTheme.shapes.large
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.5.dp,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = stringResource(R.string.action_rendering_busy),
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                }

                else -> {
                    Button(
                        onClick = onStartRecordingClick,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(58.dp)
                            .testTag("start_recording_button"),
                        shape = MaterialTheme.shapes.large,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        contentPadding = PaddingValues(horizontal = 24.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FiberManualRecord,
                            contentDescription = stringResource(R.string.cd_record_button),
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = stringResource(R.string.action_start_recording),
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                }
            }

            // Configurable Auto-Stop Timer Section
            StudioSettingsCard(
                title = stringResource(R.string.section_timer_duration),
                icon = Icons.Rounded.Schedule,
                trailingBadge = "${config.durationMinutes} min"
            ) {
                val presets = listOf(1, 5, 15, 30, 60)
                val isCustom = config.durationMinutes !in presets

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    presets.forEach { mins ->
                        val selected = config.durationMinutes == mins
                        FilterChip(
                            selected = selected,
                            enabled = !isBusy,
                            onClick = { onSelectDurationMinutes(mins) },
                            label = { Text("${mins}m") },
                            modifier = Modifier.testTag("timer_preset_${mins}m"),
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        )
                    }
                    FilterChip(
                        selected = isCustom,
                        enabled = !isBusy,
                        onClick = { showCustomTimerDialog = true },
                        label = {
                            Text(if (isCustom) "${config.durationMinutes}m" else "Custom")
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Tune,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        modifier = Modifier.testTag("timer_preset_custom"),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    )
                }
            }

            // Audio Source Section
            StudioSettingsCard(
                title = stringResource(R.string.section_audio_source),
                icon = Icons.Rounded.GraphicEq,
                trailingBadge = config.audioSource.displayName
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AudioSourceMode.entries.forEach { mode ->
                        val selected = config.audioSource == mode
                        val chipIcon = when (mode) {
                            AudioSourceMode.INTERNAL_AND_MIC -> Icons.Rounded.GraphicEq
                            AudioSourceMode.INTERNAL_ONLY -> Icons.Rounded.VolumeUp
                            AudioSourceMode.MICROPHONE_ONLY -> Icons.Rounded.Mic
                            AudioSourceMode.MUTED -> Icons.Rounded.MicOff
                        }
                        FilterChip(
                            selected = selected,
                            enabled = !isBusy,
                            onClick = { onSelectAudioSource(mode) },
                            label = { Text(mode.displayName) },
                            leadingIcon = {
                                Icon(
                                    imageVector = chipIcon,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            modifier = Modifier.testTag("audio_source_${mode.name.lowercase()}"),
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                selectedLeadingIconColor = MaterialTheme.colorScheme.secondary
                            )
                        )
                    }
                }
            }

            // Video & Render Profile Section
            StudioSettingsCard(
                title = stringResource(R.string.section_video_profile),
                icon = Icons.Rounded.HighQuality,
                trailingBadge = "H.264 + AAC"
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    VideoQualityProfile.entries.forEach { profile ->
                        val selected = config.videoQuality == profile
                        FilterChip(
                            selected = selected,
                            enabled = !isBusy,
                            onClick = { onSelectVideoQuality(profile) },
                            label = {
                                val mbps = profile.videoBitrateBps / 1_000_000f
                                Text("${profile.label} (${String.format(java.util.Locale.US, "%.1f", mbps)} Mbps)")
                            },
                            modifier = Modifier.testTag("quality_${profile.name.lowercase()}"),
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                selectedLabelColor = MaterialTheme.colorScheme.onSurface
                            )
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoDelete,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = stringResource(R.string.auto_cleanup_title),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = stringResource(R.string.auto_cleanup_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Switch(
                        checked = config.autoCleanupTemp,
                        enabled = !isBusy,
                        onCheckedChange = onToggleAutoCleanup,
                        modifier = Modifier.testTag("auto_cleanup_switch"),
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = MaterialTheme.colorScheme.onSecondary,
                            checkedTrackColor = MaterialTheme.colorScheme.secondary
                        )
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
        }
    }

    if (showCustomTimerDialog) {
        CustomDurationDialog(
            initialMinutes = config.durationMinutes,
            onDismiss = { showCustomTimerDialog = false },
            onConfirm = { minutes ->
                onSelectDurationMinutes(minutes)
                showCustomTimerDialog = false
            }
        )
    }
}

@Composable
private fun StudioSettingsCard(
    title: String,
    icon: ImageVector,
    trailingBadge: String,
    content: @Composable () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Text(
                    text = trailingBadge,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            content()
        }
    }
}

@Composable
private fun CustomDurationDialog(
    initialMinutes: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit
) {
    var inputText by remember { mutableStateOf(initialMinutes.toString()) }
    val parsed = inputText.toIntOrNull()
    val isValid = parsed != null && parsed in 1..120

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.custom_timer_title),
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.custom_timer_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = inputText,
                    onValueChange = { raw -> inputText = raw.filter { it.isDigit() }.take(3) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    suffix = { Text("min") },
                    isError = inputText.isNotEmpty() && !isValid,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("custom_timer_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { if (parsed != null) onConfirm(parsed) },
                enabled = isValid,
                modifier = Modifier.testTag("custom_timer_apply_button")
            ) {
                Text(stringResource(R.string.action_apply))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}
