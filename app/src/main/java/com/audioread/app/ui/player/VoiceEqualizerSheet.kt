package com.audioread.app.ui.player

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.audioread.app.data.prefs.UserPreferences
import com.audioread.app.playback.VoiceEqConfig
import com.audioread.app.playback.VoiceEqPreset
import com.audioread.app.ui.theme.GlassBottomSheet
import com.audioread.app.ui.theme.GlassPanel
import com.audioread.app.ui.theme.GlassSectionButton
import com.audioread.app.ui.theme.GlassTokens
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Primary "Voice & Clarity" sheet kept compact and calm (~46% screen height).
 * Volume Boost, Voice Leveler, Quick Presets, Skip Silence & Mono Mixdown are immediately accessible,
 * while the full 6-band frequency curve & sliders live inside [EqualizerBandsSubSheet].
 */
@Composable
fun VoiceEqualizerSheet(
    preferences: UserPreferences,
    onDismiss: () -> Unit,
    onToggleEq: (Boolean) -> Unit,
    onSelectPreset: (VoiceEqPreset) -> Unit,
    onChangeBandGain: (Int, Float) -> Unit,
    onToggleVoiceLeveler: (Boolean) -> Unit,
    onChangeVolumeBoost: (Float) -> Unit,
    onToggleSkipSilence: (Boolean) -> Unit,
    onToggleMonoMixdown: (Boolean) -> Unit
) {
    var showEqBandsSubSheet by remember { mutableStateOf(false) }

    val summaryParts = buildList {
        if (preferences.volumeBoostDb > 0.1f) {
            add("Boost +${String.format(Locale.US, "%.1f", preferences.volumeBoostDb)} dB")
        }
        if (preferences.voiceLevelerEnabled) add("Leveler")
        if (preferences.eqEnabled && preferences.eqPreset != VoiceEqPreset.OFF) {
            add(preferences.eqPreset.label)
        }
    }
    val summaryText = if (summaryParts.isEmpty()) "Natural unmodified playback" else summaryParts.joinToString(" · ")
    val eqBadge = if (preferences.eqEnabled && preferences.eqPreset != VoiceEqPreset.OFF) {
        preferences.eqPreset.label
    } else {
        "Off"
    }

    GlassBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Voice & Clarity",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = summaryText,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (summaryParts.isNotEmpty()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TextButton(onClick = onDismiss) {
                    Text("Done")
                }
            }

            // Volume Boost right at the top for immediate one-thumb reachability
            GlassPanel(
                shape = RoundedCornerShape(18.dp),
                accentTint = if (preferences.volumeBoostDb > 0.1f) MaterialTheme.colorScheme.primary else Color.Transparent,
                shadowElevation = 0.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = "Volume Boost",
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "Clean preamp gain with limiter",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Surface(
                            shape = CircleShape,
                            color = if (preferences.volumeBoostDb > 0.1f) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.6f)
                            }
                        ) {
                            Text(
                                text = "+${String.format(Locale.US, "%.1f", preferences.volumeBoostDb)} dB",
                                style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                                color = if (preferences.volumeBoostDb > 0.1f) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                    Slider(
                        value = preferences.volumeBoostDb,
                        onValueChange = { raw ->
                            val snapped = (raw * 2f).roundToInt() / 2f
                            onChangeVolumeBoost(VoiceEqConfig.clampBoostDb(snapped))
                        },
                        valueRange = 0f..VoiceEqConfig.MAX_BOOST_DB
                    )
                }
            }

            // Voice Leveler
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        text = "Voice Leveler",
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = "Lifts quiet whispers & tames loud peaks",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = preferences.voiceLevelerEnabled,
                    onCheckedChange = onToggleVoiceLeveler
                )
            }

            // Quick EQ Presets Strip (never resets Volume Boost or Leveler)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Voice Presets",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    VoiceEqPreset.entries.forEach { preset ->
                        FilterChip(
                            selected = preferences.eqPreset == preset && (preset == VoiceEqPreset.OFF || preferences.eqEnabled),
                            onClick = { onSelectPreset(preset) },
                            label = { Text(preset.label) }
                        )
                    }
                }
            }

            // Focused entry point to 6-band Graphic EQ sub-popup
            GlassSectionButton(
                icon = Icons.Rounded.GraphicEq,
                title = "6-Band Graphic Equalizer",
                subtitle = "Fine-tune 60 Hz – 7.5 kHz speech curve",
                badgeText = eqBadge,
                badgeActive = preferences.eqEnabled && preferences.eqPreset != VoiceEqPreset.OFF,
                onClick = { showEqBandsSubSheet = true }
            )

            // Side-by-side compact pills for Skip Silence & Mono Mixdown
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                CompactTogglePill(
                    label = "Skip Silence",
                    checked = preferences.skipSilenceEnabled,
                    onToggle = { onToggleSkipSilence(!preferences.skipSilenceEnabled) },
                    modifier = Modifier.weight(1f)
                )
                CompactTogglePill(
                    label = "Mono Mixdown",
                    checked = preferences.monoMixdownEnabled,
                    onToggle = { onToggleMonoMixdown(!preferences.monoMixdownEnabled) },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }

    if (showEqBandsSubSheet) {
        EqualizerBandsSubSheet(
            preferences = preferences,
            onBack = { showEqBandsSubSheet = false },
            onToggleEq = onToggleEq,
            onSelectPreset = onSelectPreset,
            onChangeBandGain = onChangeBandGain
        )
    }
}

@Composable
private fun CompactTogglePill(
    label: String,
    checked: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = GlassTokens.isDarkSurface()
    val scheme = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (checked) scheme.primary.copy(alpha = 0.16f) else GlassTokens.pillFill(isDark),
        border = BorderStroke(
            width = 1.dp,
            brush = GlassTokens.specularBorderBrush(
                isDark = isDark,
                accent = if (checked) scheme.primary else Color.Transparent
            )
        ),
        modifier = modifier
            .height(48.dp)
            .clickable(onClick = onToggle)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Medium,
                color = if (checked) scheme.primary else scheme.onSurface
            )
            Surface(
                shape = CircleShape,
                color = if (checked) scheme.primary else scheme.outlineVariant.copy(alpha = 0.55f),
                modifier = Modifier.size(10.dp)
            ) {}
        }
    }
}

@Composable
private fun EqualizerBandsSubSheet(
    preferences: UserPreferences,
    onBack: () -> Unit,
    onToggleEq: (Boolean) -> Unit,
    onSelectPreset: (VoiceEqPreset) -> Unit,
    onChangeBandGain: (Int, Float) -> Unit
) {
    val activeGains = if (preferences.eqEnabled) {
        VoiceEqConfig.normalizeGains(preferences.eqBandGainsDb)
    } else {
        VoiceEqConfig.ZERO_GAINS
    }

    GlassBottomSheet(onDismissRequest = onBack) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    IconButton(onClick = onBack, modifier = Modifier.size(44.dp)) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back to Voice & Clarity")
                    }
                    Column {
                        Text(
                            text = "6-Band Equalizer",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = preferences.eqPreset.subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Switch(
                    checked = preferences.eqEnabled,
                    onCheckedChange = onToggleEq
                )
            }

            EqCurvePreviewCard(
                gainsDb = activeGains,
                enabled = preferences.eqEnabled
            )

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                VoiceEqConfig.bands.forEachIndexed { idx, band ->
                    val gain = preferences.eqBandGainsDb.getOrElse(idx) { 0f }
                    val sign = if (gain > 0f) "+" else ""
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Column(modifier = Modifier.width(62.dp)) {
                            Text(
                                text = band.shortFreqLabel,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = band.roleLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Slider(
                            value = gain,
                            onValueChange = { raw ->
                                onChangeBandGain(idx, VoiceEqConfig.clampGainDb(raw))
                            },
                            valueRange = VoiceEqConfig.MIN_GAIN_DB..VoiceEqConfig.MAX_GAIN_DB,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = String.format(Locale.US, "%s%.1f dB", sign, gain),
                            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                            fontWeight = FontWeight.Medium,
                            color = if (gain != 0f) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.width(56.dp)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(onClick = { onSelectPreset(VoiceEqPreset.OFF) }) {
                    Text("Reset EQ Bands")
                }
                Spacer(Modifier.width(8.dp))
                TextButton(onClick = onBack) {
                    Text("Done")
                }
            }
        }
    }
}

@Composable
private fun EqCurvePreviewCard(
    gainsDb: List<Float>,
    enabled: Boolean
) {
    val isDark = GlassTokens.isDarkSurface()
    val lineColor = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
    val gridColor = MaterialTheme.colorScheme.outlineVariant

    GlassPanel(
        shape = RoundedCornerShape(16.dp),
        fillOverride = GlassTokens.pillFill(isDark),
        shadowElevation = 0.dp,
        modifier = Modifier
            .fillMaxWidth()
            .height(96.dp)
    ) {
        Box(modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 12.dp)) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val midY = h / 2f

                listOf(0.25f, 0.5f, 0.75f).forEach { frac ->
                    val y = h * frac
                    drawLine(
                        color = gridColor.copy(alpha = if (frac == 0.5f) 0.8f else 0.35f),
                        start = Offset(0f, y),
                        end = Offset(w, y),
                        strokeWidth = if (frac == 0.5f) 1.5.dp.toPx() else 1.dp.toPx()
                    )
                }

                val points = gainsDb.mapIndexed { idx, db ->
                    val x = if (gainsDb.size <= 1) w / 2f else (idx.toFloat() / (gainsDb.size - 1)) * w
                    val norm = (db / VoiceEqConfig.MAX_GAIN_DB).coerceIn(-1f, 1f)
                    val y = midY - (norm * (h * 0.42f))
                    Offset(x, y)
                }

                if (points.size >= 2) {
                    val strokePath = Path().apply {
                        moveTo(points.first().x, points.first().y)
                        for (i in 0 until points.lastIndex) {
                            val p0 = points[i]
                            val p1 = points[i + 1]
                            val cx = (p0.x + p1.x) / 2f
                            cubicTo(cx, p0.y, cx, p1.y, p1.x, p1.y)
                        }
                    }

                    val fillPath = Path().apply {
                        addPath(strokePath)
                        lineTo(points.last().x, midY)
                        lineTo(points.first().x, midY)
                        close()
                    }

                    drawPath(
                        path = fillPath,
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                lineColor.copy(alpha = 0.28f),
                                lineColor.copy(alpha = 0.04f)
                            )
                        )
                    )
                    drawPath(
                        path = strokePath,
                        color = lineColor,
                        style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round)
                    )
                    points.forEach { pt ->
                        drawCircle(
                            color = lineColor,
                            radius = 3.8.dp.toPx(),
                            center = pt
                        )
                    }
                }
            }
        }
    }
}
