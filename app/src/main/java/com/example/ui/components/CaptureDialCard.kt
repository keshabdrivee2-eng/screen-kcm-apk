package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.AudioSourceMode
import com.example.model.RecordingConfig
import com.example.model.RecordingPhase
import com.example.ui.util.formatCountdownMs
import com.example.ui.util.formatFileSize
import com.example.ui.util.formatFrameCount

@Composable
fun CaptureDialCard(
    config: RecordingConfig,
    phase: RecordingPhase,
    modifier: Modifier = Modifier
) {
    val isRecording = phase is RecordingPhase.Recording
    val isRendering = phase is RecordingPhase.Rendering

    val targetProgress = when (phase) {
        is RecordingPhase.Recording -> 1f - phase.progressFraction
        is RecordingPhase.Rendering -> phase.progress
        else -> 1f
    }
    val animatedSweep by animateFloatAsState(
        targetValue = targetProgress.coerceIn(0f, 1f),
        animationSpec = spring(stiffness = 220f),
        label = "dial_sweep"
    )

    val pulseTransition = rememberInfiniteTransition(label = "rec_pulse")
    val pulseAlpha by pulseTransition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 850, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_alpha"
    )

    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val tertiaryColor = MaterialTheme.colorScheme.tertiary
    val trackColor = MaterialTheme.colorScheme.outlineVariant

    val ringColor = when {
        isRecording -> primaryColor
        isRendering -> tertiaryColor
        else -> secondaryColor
    }

    val displayTimeText = when (phase) {
        is RecordingPhase.Recording -> formatCountdownMs(phase.remainingMs)
        is RecordingPhase.Rendering -> "${(phase.progress * 100).toInt()}%"
        else -> formatCountdownMs(config.durationMs)
    }

    val timerCaption = when (phase) {
        is RecordingPhase.Recording -> stringResource(R.string.timer_remaining_label)
        is RecordingPhase.Rendering -> stringResource(R.string.status_rendering)
        else -> stringResource(R.string.timer_target_label)
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = 1.dp,
            color = if (isRecording) primaryColor.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outlineVariant
        ),
        tonalElevation = 2.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            ringColor.copy(alpha = if (isRecording) 0.11f else 0.05f),
                            Color.Transparent
                        )
                    )
                )
                .padding(horizontal = 20.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Top micro telemetry strip
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(
                                if (isRecording) primaryColor.copy(alpha = pulseAlpha)
                                else if (isRendering) tertiaryColor
                                else secondaryColor
                            )
                    )
                    Text(
                        text = when (phase) {
                            is RecordingPhase.Recording -> stringResource(R.string.status_recording)
                            is RecordingPhase.Rendering -> stringResource(R.string.status_rendering)
                            is RecordingPhase.Completed -> stringResource(R.string.status_completed)
                            is RecordingPhase.Error -> stringResource(R.string.status_error)
                            RecordingPhase.Idle -> stringResource(R.string.status_standby)
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isRecording) primaryColor else MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh
                ) {
                    Text(
                        text = "${config.targetFps} FPS • ${config.videoQuality.label}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(22.dp))

            // Radial countdown dial
            Box(
                modifier = Modifier.size(218.dp),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.matchParentSize()) {
                    val strokePx = 11.dp.toPx()
                    val inset = strokePx / 2f + 4.dp.toPx()
                    val arcSize = Size(size.width - inset * 2f, size.height - inset * 2f)
                    val topLeft = Offset(inset, inset)

                    // Outer subtle tick ring
                    drawArc(
                        color = trackColor,
                        startAngle = -90f,
                        sweepAngle = 360f,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = strokePx, cap = StrokeCap.Round)
                    )

                    // Active countdown sweep
                    drawArc(
                        brush = Brush.sweepGradient(
                            colors = listOf(
                                ringColor,
                                ringColor.copy(alpha = 0.65f),
                                ringColor
                            )
                        ),
                        startAngle = -90f,
                        sweepAngle = 360f * animatedSweep,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = strokePx, cap = StrokeCap.Round)
                    )
                }

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = timerCaption,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = displayTimeText,
                        style = MaterialTheme.typography.displayLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    val subline = when (phase) {
                        is RecordingPhase.Recording -> "Elapsed ${formatCountdownMs(phase.elapsedMs)}"
                        is RecordingPhase.Rendering -> "${formatFrameCount(phase.totalFrames)} frames"
                        else -> "${config.durationMinutes * 1_800} frames max"
                    }
                    Text(
                        text = subline,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Live Audio VU Meter when recording with audio
            AnimatedVisibility(visible = phase is RecordingPhase.Recording) {
                if (phase is RecordingPhase.Recording) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (phase.activeAudioSource != AudioSourceMode.MUTED) {
                            AudioLevelMeter(
                                level = phase.audioLevel,
                                sourceLabel = phase.activeAudioSource.displayName
                            )
                        }

                        if (!phase.audioFallbackNote.isNullOrBlank()) {
                            Text(
                                text = phase.audioFallbackNote,
                                style = MaterialTheme.typography.bodySmall,
                                color = tertiaryColor
                            )
                        }

                        // Live Telemetry Row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            TelemetryStatTile(
                                icon = Icons.Rounded.Videocam,
                                label = stringResource(R.string.frames_captured_label),
                                value = formatFrameCount(phase.framesCaptured),
                                modifier = Modifier.weight(1f)
                            )
                            TelemetryStatTile(
                                icon = Icons.Rounded.Speed,
                                label = stringResource(R.string.bitrate_label),
                                value = String.format(java.util.Locale.US, "%.1f Mbps", phase.bitrateMbps),
                                modifier = Modifier.weight(1f)
                            )
                            TelemetryStatTile(
                                icon = Icons.Rounded.GraphicEq,
                                label = stringResource(R.string.temp_buffer_label),
                                value = formatFileSize(phase.tempBufferBytes),
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AudioLevelMeter(
    level: Float,
    sourceLabel: String
) {
    val animatedLevel by animateFloatAsState(
        targetValue = level.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 90),
        label = "vu_meter"
    )
    val mint = MaterialTheme.colorScheme.secondary
    val amber = MaterialTheme.colorScheme.tertiary
    val red = MaterialTheme.colorScheme.primary
    val inactive = MaterialTheme.colorScheme.surfaceContainerHigh
    val meterCd = stringResource(R.string.cd_audio_meter)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .semantics { contentDescription = meterCd }
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "AUDIO SYNC • $sourceLabel",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "44.1 kHz AAC",
                style = MaterialTheme.typography.labelSmall,
                color = mint
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            val segments = 20
            for (i in 0 until segments) {
                val threshold = (i + 1).toFloat() / segments.toFloat()
                val lit = animatedLevel >= threshold * 0.85f && animatedLevel > 0.02f
                val segmentColor = when {
                    !lit -> inactive
                    i >= 16 -> red
                    i >= 12 -> amber
                    else -> mint
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(8.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(segmentColor)
                )
            }
        }
    }
}

@Composable
private fun TelemetryStatTile(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(13.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1
            )
        }
    }
}
