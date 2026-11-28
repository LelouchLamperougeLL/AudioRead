package com.audioread.app.ui.reader

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.audioread.app.data.db.HighlightEntity
import com.audioread.app.ui.theme.GlassBottomSheet
import com.audioread.app.ui.theme.GlassPanel
import com.audioread.app.ui.theme.GlassTokens

/**
 * Floating 2-row Liquid Acoustic Glass pill shown above or below active EPUB text selection.
 * Row 1: 5 instant-highlight color swatches + 3 stroke styles (Solid / Underline / Wavy).
 * Row 2: Note · Copy · Audio · Translate · Share.
 */
@Composable
fun SelectionToolbarOverlay(
    selection: ReaderSelection,
    containerSize: IntSize,
    initialColor: HighlightColor,
    initialStyle: HighlightStyle,
    hasAudio: Boolean,
    isDarkTheme: Boolean,
    readerBg: Color,
    readerFg: Color,
    onStyleChanged: (HighlightStyle) -> Unit,
    onQuickHighlight: (HighlightColor, HighlightStyle) -> Unit,
    onAddNote: (HighlightColor, HighlightStyle) -> Unit,
    onCopy: () -> Unit,
    onJumpAudio: () -> Unit,
    onTranslate: () -> Unit,
    onShare: () -> Unit,
    modifier: Modifier = Modifier,
    anchorOffset: IntOffset = IntOffset.Zero,
    anchorSize: IntSize = containerSize
) {
    if (containerSize.width <= 0 || containerSize.height <= 0) return

    var activeStyle by remember(selection.cfi) { mutableStateOf(initialStyle) }
    var toolbarSize by remember { mutableStateOf(IntSize.Zero) }

    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val statusBarTopPx = WindowInsets.statusBars.getTop(density)
    val safeMarginPx = with(density) { 12.dp.roundToPx() }
    val gapPx = with(density) { 16.dp.roundToPx() }

    val defaultW = with(density) { 332.dp.roundToPx() }
    val defaultH = with(density) { 116.dp.roundToPx() }
    val measuredW = toolbarSize.width.takeIf { it > 0 } ?: defaultW
    val measuredH = toolbarSize.height.takeIf { it > 0 } ?: defaultH

    val safeContainerW = containerSize.width.coerceAtLeast(1).toFloat()
    val safeContainerH = containerSize.height.coerceAtLeast(1).toFloat()
    val effectiveAnchorSize = if (anchorSize.width > 0 && anchorSize.height > 0) anchorSize else containerSize
    val mappedRect = remember(selection.rect, anchorOffset, effectiveAnchorSize, containerSize) {
        ReaderSelectionRect(
            leftFraction = ((anchorOffset.x + selection.rect.leftFraction * effectiveAnchorSize.width) / safeContainerW).coerceIn(0f, 1f),
            topFraction = ((anchorOffset.y + selection.rect.topFraction * effectiveAnchorSize.height) / safeContainerH).coerceIn(0f, 1f),
            rightFraction = ((anchorOffset.x + selection.rect.rightFraction * effectiveAnchorSize.width) / safeContainerW).coerceIn(0f, 1f),
            bottomFraction = ((anchorOffset.y + selection.rect.bottomFraction * effectiveAnchorSize.height) / safeContainerH).coerceIn(0f, 1f)
        )
    }

    val rawOffset = remember(
        mappedRect,
        containerSize,
        measuredW,
        measuredH,
        statusBarTopPx
    ) {
        val (x, y) = computeSelectionToolbarOffset(
            selectionRect = mappedRect,
            containerWidthPx = containerSize.width,
            containerHeightPx = containerSize.height,
            toolbarWidthPx = measuredW,
            toolbarHeightPx = measuredH,
            marginPx = safeMarginPx,
            gapPx = gapPx
        )
        val minY = statusBarTopPx + safeMarginPx
        val maxY = (containerSize.height - measuredH - safeMarginPx).coerceAtLeast(minY)
        IntOffset(x, y.coerceIn(minY, maxY))
    }

    val fillOverride = if (isDarkTheme) {
        GlassTokens.sheetFill(isDark = true)
    } else {
        lerp(readerBg, Color.White, 0.42f).copy(alpha = 0.96f)
    }
    val contentColor = if (isDarkTheme) {
        MaterialTheme.colorScheme.onSurface
    } else {
        readerFg
    }
    val hairlineColor = contentColor.copy(alpha = if (isDarkTheme) 0.14f else 0.12f)
    val accentTint = Color(initialColor.argb)

    Box(modifier = modifier.fillMaxSize()) {
        GlassPanel(
            shape = RoundedCornerShape(24.dp),
            accentTint = accentTint,
            fillOverride = fillOverride,
            shadowElevation = 18.dp,
            modifier = Modifier
                .offset { rawOffset }
                .widthIn(min = 304.dp, max = 356.dp)
                .onGloballyPositioned { coords ->
                    if (coords.size != toolbarSize) {
                        toolbarSize = coords.size
                    }
                }
        ) {
            Column(
                modifier = Modifier
                    .width(IntrinsicSize.Max)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // Row 1: 5 Instant Color Dots + Style Toggle Pills
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        HighlightColor.entries.forEach { color ->
                            val swatch = Color(color.argb)
                            val isSelected = color == initialColor
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .clickable {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onQuickHighlight(color, activeStyle)
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(if (isSelected) 24.dp else 21.dp)
                                        .clip(CircleShape)
                                        .background(swatch)
                                        .border(
                                            width = if (isSelected) 2.dp else 1.dp,
                                            color = if (isSelected) {
                                                contentColor.copy(alpha = 0.88f)
                                            } else {
                                                contentColor.copy(alpha = 0.22f)
                                            },
                                            shape = CircleShape
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (isSelected) {
                                        Icon(
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = "${color.label} selected",
                                            tint = Color(0xFF1A1612),
                                            modifier = Modifier.size(13.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .padding(horizontal = 4.dp)
                            .width(1.dp)
                            .height(22.dp)
                            .background(hairlineColor)
                    )

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        HighlightStyle.entries.forEach { style ->
                            val selected = style == activeStyle
                            HighlightStyleGlyphChip(
                                style = style,
                                selected = selected,
                                accentColor = accentTint,
                                contentColor = contentColor,
                                isDarkTheme = isDarkTheme,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    activeStyle = style
                                    onStyleChanged(style)
                                }
                            )
                        }
                    }
                }

                HorizontalDivider(color = hairlineColor)

                // Row 2: Action Row (Note · Copy · Audio · Translate · Share)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    SelectionActionItem(
                        icon = Icons.Rounded.EditNote,
                        label = "Note",
                        contentColor = contentColor,
                        onClick = { onAddNote(initialColor, activeStyle) }
                    )
                    SelectionActionItem(
                        icon = Icons.Rounded.ContentCopy,
                        label = "Copy",
                        contentColor = contentColor,
                        onClick = onCopy
                    )
                    SelectionActionItem(
                        icon = Icons.Rounded.Headphones,
                        label = "Audio",
                        contentColor = contentColor,
                        enabled = hasAudio,
                        onClick = onJumpAudio
                    )
                    SelectionActionItem(
                        icon = Icons.Rounded.Translate,
                        label = "Translate",
                        contentColor = contentColor,
                        onClick = onTranslate
                    )
                    SelectionActionItem(
                        icon = Icons.Rounded.Share,
                        label = "Share",
                        contentColor = contentColor,
                        onClick = onShare
                    )
                }
            }
        }
    }
}

@Composable
private fun HighlightStyleGlyphChip(
    style: HighlightStyle,
    selected: Boolean,
    accentColor: Color,
    contentColor: Color,
    isDarkTheme: Boolean,
    onClick: () -> Unit
) {
    val bg = when {
        selected -> accentColor.copy(alpha = if (isDarkTheme) 0.28f else 0.34f)
        else -> contentColor.copy(alpha = if (isDarkTheme) 0.08f else 0.06f)
    }
    val border = if (selected) accentColor.copy(alpha = 0.8f) else contentColor.copy(alpha = 0.14f)

    Box(
        modifier = Modifier
            .size(width = 32.dp, height = 30.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        when (style) {
            HighlightStyle.SOLID -> {
                Box(
                    modifier = Modifier
                        .size(width = 16.dp, height = 10.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(accentColor.copy(alpha = 0.85f))
                )
            }
            HighlightStyle.UNDERLINE -> {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "A",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = contentColor,
                        lineHeight = 11.sp
                    )
                    Box(
                        modifier = Modifier
                            .size(width = 15.dp, height = 2.5.dp)
                            .clip(CircleShape)
                            .background(accentColor)
                    )
                }
            }
            HighlightStyle.WAVY -> {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(1.dp)
                ) {
                    Text(
                        text = "A",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = contentColor,
                        lineHeight = 11.sp
                    )
                    Canvas(modifier = Modifier.size(width = 16.dp, height = 4.dp)) {
                        val path = Path().apply {
                            val midY = size.height * 0.5f
                            val step = size.width / 4f
                            moveTo(0f, midY)
                            lineTo(step * 0.5f, 0f)
                            lineTo(step * 1.5f, size.height)
                            lineTo(step * 2.5f, 0f)
                            lineTo(step * 3.5f, size.height)
                            lineTo(size.width, midY)
                        }
                        drawPath(
                            path = path,
                            color = accentColor,
                            style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SelectionActionItem(
    icon: ImageVector,
    label: String,
    contentColor: Color,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val alpha = if (enabled) 0.92f else 0.36f
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = contentColor.copy(alpha = alpha),
            modifier = Modifier.size(19.dp)
        )
        Text(
            text = label,
            fontSize = 10.sp,
            fontWeight = FontWeight.Medium,
            color = contentColor.copy(alpha = if (enabled) 0.84f else 0.36f),
            maxLines = 1
        )
    }
}

/**
 * Sheet for creating a note-backed highlight from active selection OR editing/deleting an existing highlight.
 */
@Composable
fun HighlightEditorSheet(
    quoteText: String,
    chapterLabel: String?,
    progressFraction: Float?,
    initialNote: String?,
    initialColor: HighlightColor,
    initialStyle: HighlightStyle,
    isExisting: Boolean,
    onDismiss: () -> Unit,
    onSave: (color: HighlightColor, style: HighlightStyle, note: String) -> Unit,
    onDelete: (() -> Unit)? = null,
    onCopyQuote: () -> Unit,
    onShareQuote: () -> Unit
) {
    var selectedColor by remember(quoteText, initialColor) { mutableStateOf(initialColor) }
    var selectedStyle by remember(quoteText, initialStyle) { mutableStateOf(initialStyle) }
    var noteText by remember(quoteText, initialNote) { mutableStateOf(initialNote.orEmpty()) }

    val swatchColor = Color(selectedColor.argb)
    val isDark = GlassTokens.isDarkSurface()

    GlassBottomSheet(
        onDismissRequest = onDismiss,
        accentGlow = swatchColor
    ) {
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
                        text = if (isExisting) "Edit Highlight & Note" else "New Note",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    val sub = buildList {
                        chapterLabel?.takeIf { it.isNotBlank() }?.let { add(it) }
                        progressFraction?.takeIf { it > 0f }?.let {
                            add("${(it * 100f).toInt().coerceIn(0, 100)}%")
                        }
                    }.joinToString(" · ")
                    if (sub.isNotBlank()) {
                        Text(
                            text = sub,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Row {
                    IconButton(onClick = onCopyQuote) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy quote")
                    }
                    IconButton(onClick = onShareQuote) {
                        Icon(Icons.Rounded.Share, contentDescription = "Share quote")
                    }
                }
            }

            // Highlighted Passage Preview Card
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = when (selectedStyle) {
                    HighlightStyle.SOLID -> swatchColor.copy(alpha = if (isDark) 0.16f else 0.24f)
                    HighlightStyle.UNDERLINE,
                    HighlightStyle.WAVY -> GlassTokens.pillFill(isDark)
                },
                border = BorderStroke(1.dp, swatchColor.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .width(4.dp)
                            .height(48.dp)
                            .clip(CircleShape)
                            .background(swatchColor)
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(max = 120.dp)
                            .verticalScroll(rememberScrollState())
                    ) {
                        Text(
                            text = quoteText.trim(),
                            style = MaterialTheme.typography.bodyMedium.copy(
                                textDecoration = if (selectedStyle != HighlightStyle.SOLID) {
                                    TextDecoration.Underline
                                } else {
                                    TextDecoration.None
                                }
                            ),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            // Color & Style Pickers
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    HighlightColor.entries.forEach { color ->
                        val c = Color(color.argb)
                        val selected = color == selectedColor
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(c)
                                .border(
                                    width = if (selected) 2.5.dp else 1.dp,
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.onSurface
                                    } else {
                                        MaterialTheme.colorScheme.outlineVariant
                                    },
                                    shape = CircleShape
                                )
                                .clickable { selectedColor = color },
                            contentAlignment = Alignment.Center
                        ) {
                            if (selected) {
                                Icon(
                                    Icons.Rounded.Check,
                                    contentDescription = color.label,
                                    tint = Color(0xFF1A1612),
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    HighlightStyle.entries.forEach { style ->
                        val selected = style == selectedStyle
                        Surface(
                            onClick = { selectedStyle = style },
                            shape = RoundedCornerShape(10.dp),
                            color = if (selected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                GlassTokens.pillFill(isDark)
                            },
                            border = BorderStroke(
                                1.dp,
                                if (selected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                                }
                            )
                        ) {
                            Text(
                                text = style.shortLabel,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }

            OutlinedTextField(
                value = noteText,
                onValueChange = { noteText = it },
                label = { Text("Note") },
                placeholder = { Text("Add a personal note or thought...") },
                minLines = 3,
                maxLines = 6,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (isExisting && onDelete != null) {
                    TextButton(
                        onClick = onDelete,
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.error
                        )
                    ) {
                        Icon(
                            Icons.Rounded.DeleteOutline,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Delete")
                    }
                } else {
                    TextButton(onClick = onDismiss) {
                        Text("Cancel")
                    }
                }

                Button(
                    onClick = { onSave(selectedColor, selectedStyle, noteText) }
                ) {
                    Text(if (isExisting) "Save Changes" else "Save Highlight")
                }
            }
        }
    }
}
