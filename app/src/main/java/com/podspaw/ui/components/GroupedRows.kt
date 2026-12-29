package com.podspaw.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gpo.yoin.symbols.YoinSymbols
import com.podspaw.R
import com.podspaw.ui.components.seam.seamText
import com.podspaw.ui.theme.ContinuousRoundedCornerShape
import com.podspaw.ui.theme.LocalPageBackdrop
import com.podspaw.ui.theme.cardBorderColor
import com.podspaw.ui.theme.cardContainerColor
import com.podspaw.ui.theme.nestedControlContainerColor
import com.podspaw.ui.theme.podsIsDark
import com.podspaw.ui.theme.withTabularFigures

/** Vertical gap between connected rows inside one tonal group. */
val GroupedRowGap = 2.dp

/** Corner shape for a row at [index] inside a group of [count] connected rows. */
fun groupedRowShape(index: Int, count: Int): Shape = when {
    count <= 1 -> ContinuousRoundedCornerShape(24.dp)
    index == 0 -> RoundedCornerShape(
        topStart = 24.dp,
        topEnd = 24.dp,
        bottomStart = 6.dp,
        bottomEnd = 6.dp,
    )
    index == count - 1 -> RoundedCornerShape(
        topStart = 6.dp,
        topEnd = 6.dp,
        bottomStart = 24.dp,
        bottomEnd = 24.dp,
    )
    else -> RoundedCornerShape(6.dp)
}

/** Single calm primary-colored section label above a tonal group (no ALL-CAPS, no icons). */
@Composable
fun CalmSectionLabel(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.Medium,
        modifier = modifier.padding(start = 8.dp, bottom = 6.dp),
    )
}

/** Connected tonal switch row without leading icon or trailing arrow. */
@Composable
fun GroupedSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    shape: Shape,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    enabled: Boolean = true,
    highlight: State<Float>? = null,
) {
    val haptics = LocalHapticFeedback.current
    val scheme = MaterialTheme.colorScheme
    val dark = LocalPageBackdrop.current?.dark ?: podsIsDark()
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.45f)
            .clip(shape)
            .clickable(enabled = enabled) {
                haptics.performHapticFeedback(HapticFeedbackType.ToggleOn)
                onCheckedChange(!checked)
            },
        shape = shape,
        color = scheme.cardContainerColor(dark),
        border = if (dark) null else BorderStroke(0.75.dp, scheme.cardBorderColor(dark = false).copy(alpha = 0.7f)),
    ) {
        val tint = if (highlight == null) Modifier else Modifier.drawBehind {
            drawRect(scheme.primary, alpha = highlight.value.coerceIn(0f, 1f) * if (dark) 0.32f else 0.22f)
        }
        Row(
            modifier = tint.padding(horizontal = 18.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f).seamText()) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Normal,
                    color = scheme.onSurface,
                )
                if (!subtitle.isNullOrBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                    )
                }
            }
            Switch(
                checked = checked,
                enabled = enabled,
                onCheckedChange = {
                    haptics.performHapticFeedback(HapticFeedbackType.ToggleOn)
                    onCheckedChange(it)
                },
            )
        }
    }
}

/** Connected tonal row holding a single text-only connected button group. */
@Composable
fun GroupedSegmentedRow(
    title: String,
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    shape: Shape,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    enabled: Boolean = true,
) {
    val haptics = LocalHapticFeedback.current
    val scheme = MaterialTheme.colorScheme
    val dark = LocalPageBackdrop.current?.dark ?: podsIsDark()
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.45f),
        shape = shape,
        color = scheme.cardContainerColor(dark),
        border = if (dark) null else BorderStroke(0.75.dp, scheme.cardBorderColor(dark = false).copy(alpha = 0.7f)),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(modifier = Modifier.seamText()) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = scheme.onSurface,
                )
                if (!subtitle.isNullOrBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
            ) {
                options.forEachIndexed { idx, label ->
                    val checked = idx == selectedIndex
                    val btnShapes = when (idx) {
                        0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                        options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                        else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                    }
                    ToggleButton(
                        checked = checked,
                        enabled = enabled,
                        onCheckedChange = {
                            if (!enabled) return@ToggleButton
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            onSelect(idx)
                        },
                        shapes = btnShapes,
                        colors = ToggleButtonDefaults.toggleButtonColors(
                            containerColor = scheme.nestedControlContainerColor(dark),
                            contentColor = scheme.onSurfaceVariant,
                            checkedContainerColor = scheme.primary,
                            checkedContentColor = scheme.onPrimary,
                        ),
                        contentPadding = PaddingValues(horizontal = 6.dp),
                        modifier = Modifier.weight(1f).height(40.dp),
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

/** Connected tonal row for multi-select toggles (e.g., stem cycle modes). */
@Composable
fun GroupedMultiToggleRow(
    title: String,
    items: List<Pair<String, Boolean>>,
    onToggle: (Int) -> Unit,
    shape: Shape,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val haptics = LocalHapticFeedback.current
    val scheme = MaterialTheme.colorScheme
    val dark = LocalPageBackdrop.current?.dark ?: podsIsDark()
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.45f),
        shape = shape,
        color = scheme.cardContainerColor(dark),
        border = if (dark) null else BorderStroke(0.75.dp, scheme.cardBorderColor(dark = false).copy(alpha = 0.7f)),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = scheme.onSurface,
                modifier = Modifier.seamText(),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
            ) {
                items.forEachIndexed { idx, (label, checked) ->
                    val btnShapes = when (idx) {
                        0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                        items.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                        else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                    }
                    val weight = if (label.length >= 10) 1.35f else 1f
                    ToggleButton(
                        checked = checked,
                        enabled = enabled,
                        onCheckedChange = {
                            if (!enabled) return@ToggleButton
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            onToggle(idx)
                        },
                        shapes = btnShapes,
                        colors = ToggleButtonDefaults.toggleButtonColors(
                            containerColor = scheme.nestedControlContainerColor(dark),
                            contentColor = scheme.onSurfaceVariant,
                            checkedContainerColor = scheme.primary,
                            checkedContentColor = scheme.onPrimary,
                        ),
                        contentPadding = PaddingValues(horizontal = 4.dp),
                        modifier = Modifier.weight(weight).height(40.dp),
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

/** Connected tonal action/info row (zero leading icon, zero trailing chevron/arrow). */
@Composable
fun GroupedActionRow(
    title: String,
    shape: Shape,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    value: String? = null,
    actionText: String? = null,
    minHeight: Dp = Dp.Unspecified,
    containerColor: Color = Color.Unspecified,
    titleColor: Color = Color.Unspecified,
    titleFontWeight: FontWeight = FontWeight.Normal,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
) {
    val scheme = MaterialTheme.colorScheme
    val dark = LocalPageBackdrop.current?.dark ?: podsIsDark()
    val resolvedContainer = if (containerColor.isSpecified) containerColor else scheme.cardContainerColor(dark)
    val resolvedTitleColor = if (titleColor.isSpecified) titleColor else scheme.onSurface
    val rowBorder = if (dark || containerColor.isSpecified) {
        null
    } else {
        BorderStroke(0.75.dp, scheme.cardBorderColor(dark = false).copy(alpha = 0.7f))
    }
    val clickMod = if (onClick != null) {
        Modifier.clickable(enabled = enabled, onClick = onClick)
    } else {
        Modifier
    }
    val heightMod = if (minHeight != Dp.Unspecified) {
        Modifier.heightIn(min = minHeight)
    } else {
        Modifier
    }
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .then(heightMod)
            .alpha(if (enabled) 1f else 0.45f)
            .clip(shape)
            .then(clickMod),
        shape = shape,
        color = resolvedContainer,
        border = rowBorder,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 15.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f).seamText()) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = titleFontWeight,
                    color = resolvedTitleColor,
                )
                if (!subtitle.isNullOrBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                    )
                }
            }
            if (!value.isNullOrBlank()) {
                Text(
                    text = value,
                    style = MaterialTheme.typography.bodyMedium.withTabularFigures(),
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (!actionText.isNullOrBlank()) {
                Text(
                    text = actionText,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium,
                    color = scheme.primary,
                    maxLines = 1,
                )
            }
        }
    }
}

/** Connected tonal slider row with tabular numeric readout. */
@Composable
fun GroupedSliderRow(
    title: String,
    valueLabel: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    shape: Shape,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onValueChangeFinished: (() -> Unit)? = null,
    enabled: Boolean = true,
    sliderModifier: Modifier = Modifier,
) {
    GroupedSliderRow(title, shape, modifier, subtitle, enabled, valueLabel) {
        Slider(
            modifier = sliderModifier,
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = onValueChange,
            onValueChangeFinished = onValueChangeFinished,
            valueRange = valueRange,
            enabled = enabled,
            colors = SliderDefaults.colors(inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest),
        )
    }
}

/** A slider with its own inline readout can omit the trailing header label. */
@Composable
internal fun GroupedSliderRow(
    title: String,
    shape: Shape,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    enabled: Boolean = true,
    valueLabel: String? = null,
    slider: @Composable () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val dark = LocalPageBackdrop.current?.dark ?: podsIsDark()
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.45f),
        shape = shape,
        color = scheme.cardContainerColor(dark),
        border = if (dark) null else BorderStroke(0.75.dp, scheme.cardBorderColor(dark = false).copy(alpha = 0.7f)),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Column(modifier = Modifier.weight(1f).seamText()) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.bodyLarge,
                        color = scheme.onSurface,
                    )
                    if (!subtitle.isNullOrBlank()) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                }
                if (valueLabel != null) {
                    Text(
                        text = valueLabel,
                        style = MaterialTheme.typography.labelLarge.withTabularFigures(),
                        fontWeight = FontWeight.Medium,
                        color = scheme.primary,
                    )
                }
            }
            slider()
        }
    }
}

/** Yoin-style pinned pushed-page header: circular back button beside a single-line title. */
@Composable
fun CalmSubPageHeader(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val dark = LocalPageBackdrop.current?.dark ?: podsIsDark()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 8.dp, bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(
            onClick = onBack,
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(scheme.cardContainerColor(dark))
                .border(1.dp, scheme.cardBorderColor(dark), CircleShape),
        ) {
            Icon(
                imageVector = YoinSymbols.Back,
                contentDescription = stringResource(R.string.back),
                tint = scheme.onSurface,
                modifier = Modifier.size(20.dp),
            )
        }
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold,
            color = scheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}
