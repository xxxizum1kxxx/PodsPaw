package com.podspaw.feature.controls

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.gpo.yoin.symbols.YoinSymbols
import com.podspaw.R
import com.podspaw.data.PodsRepository
import com.podspaw.data.StemPressAction
import com.podspaw.feature.dashboard.SectionLabel
import com.podspaw.ui.components.readingWidth
import com.podspaw.ui.components.seam.seamViewport
import com.podspaw.ui.theme.ContinuousRoundedCornerShape
import com.podspaw.ui.theme.YoinMotion
import java.util.Locale

@Composable
fun ControlsScreen(onBack: () -> Unit) {
    val state by PodsRepository.state.collectAsState()
    val c = state.controls
    var renameInput by remember(state.deviceName) { mutableStateOf(state.deviceName) }
    val listState = rememberLazyListState()

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .readingWidth(max = 760.dp)
            .seamViewport(listState, underStatusBar = true),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        item { SubPageHeader(title = stringResource(R.string.entry_controls), onBack = onBack) }

        // Live 3D Head Orientation Visualizer
        item {
            HeadOrientationCard(
                pitchDeg = c.headPitchDeg,
                yawDeg = c.headYawDeg,
                trackingEnabled = c.headTrackingEnabled,
                lastGesture = c.lastHeadGesture?.name,
                onToggleTracking = { v -> PodsRepository.updateControls { it.copy(headTrackingEnabled = v) } },
            )
        }

        // Rename AirPods
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionLabel(stringResource(R.string.controls_rename))
                Surface(
                    shape = ContinuousRoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            OutlinedTextField(
                                value = renameInput,
                                onValueChange = { renameInput = it },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                            Button(onClick = { PodsRepository.renameDevice(renameInput) }) {
                                Text(stringResource(R.string.controls_save))
                            }
                        }
                        Text(
                            text = stringResource(R.string.controls_rename_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        // Press & Hold + Listening Cycle Mask
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionLabel(stringResource(R.string.controls_press_hold))
                SegmentedSettingCard(
                    title = stringResource(R.string.battery_left),
                    options = listOf(
                        stringResource(R.string.stem_nc),
                        stringResource(R.string.stem_assistant),
                        stringResource(R.string.stem_off),
                    ),
                    selectedIndex = c.leftPressAndHold.ordinal,
                    onSelect = { idx ->
                        PodsRepository.updateControls { it.copy(leftPressAndHold = StemPressAction.entries[idx]) }
                    },
                )
                SegmentedSettingCard(
                    title = stringResource(R.string.battery_right),
                    options = listOf(
                        stringResource(R.string.stem_nc),
                        stringResource(R.string.stem_assistant),
                        stringResource(R.string.stem_off),
                    ),
                    selectedIndex = c.rightPressAndHold.ordinal,
                    onSelect = { idx ->
                        PodsRepository.updateControls { it.copy(rightPressAndHold = StemPressAction.entries[idx]) }
                    },
                )
                CycleMaskCard(
                    mask = c.listeningCycleMask,
                    onToggleBit = { bit ->
                        PodsRepository.updateControls {
                            val next = it.listeningCycleMask xor (1 shl bit)
                            it.copy(listeningCycleMask = if (next == 0) it.listeningCycleMask else next)
                        }
                    },
                )
                SegmentedSettingCard(
                    title = stringResource(R.string.controls_mic_mode),
                    options = listOf(
                        stringResource(R.string.mic_auto),
                        stringResource(R.string.mic_left),
                        stringResource(R.string.mic_right),
                    ),
                    selectedIndex = c.micMode,
                    onSelect = { idx -> PodsRepository.updateControls { it.copy(micMode = idx) } },
                )
                SegmentedSettingCard(
                    title = stringResource(R.string.controls_press_speed),
                    options = listOf(
                        stringResource(R.string.speed_default),
                        stringResource(R.string.speed_slower),
                        stringResource(R.string.speed_slowest),
                    ),
                    selectedIndex = c.pressSpeed,
                    onSelect = { idx -> PodsRepository.updateControls { it.copy(pressSpeed = idx) } },
                )
                SegmentedSettingCard(
                    title = stringResource(R.string.controls_hold_duration),
                    options = listOf(
                        stringResource(R.string.speed_default),
                        stringResource(R.string.speed_slower),
                        stringResource(R.string.speed_slowest),
                    ),
                    selectedIndex = c.holdDuration,
                    onSelect = { idx -> PodsRepository.updateControls { it.copy(holdDuration = idx) } },
                )
            }
        }

        // Accessibility & Switches
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                SwitchCardRow(
                    title = stringResource(R.string.controls_anc_one_bud),
                    checked = c.ancWithOneBud,
                    onChange = { v -> PodsRepository.updateControls { it.copy(ancWithOneBud = v) } },
                )
                SwitchCardRow(
                    title = stringResource(R.string.controls_volume_swipe),
                    checked = c.volumeSwipe,
                    onChange = { v -> PodsRepository.updateControls { it.copy(volumeSwipe = v) } },
                )
                SwitchCardRow(
                    title = stringResource(R.string.controls_head_gestures),
                    checked = c.headGesturesEnabled,
                    onChange = { v -> PodsRepository.updateControls { it.copy(headGesturesEnabled = v) } },
                )
                SwitchCardRow(
                    title = stringResource(R.string.controls_sleep_pause),
                    checked = c.pauseOnSleep,
                    onChange = { v -> PodsRepository.updateControls { it.copy(pauseOnSleep = v) } },
                )
                SwitchCardRow(
                    title = stringResource(R.string.controls_allow_off),
                    checked = c.allowOffListeningMode,
                    onChange = { v -> PodsRepository.updateControls { it.copy(allowOffListeningMode = v) } },
                )
                SwitchCardRow(
                    title = stringResource(R.string.controls_camera),
                    checked = c.cameraControlEnabled,
                    onChange = { v -> PodsRepository.updateControls { it.copy(cameraControlEnabled = v) } },
                )
            }
        }
    }
}

@Composable
private fun HeadOrientationCard(
    pitchDeg: Float,
    yawDeg: Float,
    trackingEnabled: Boolean,
    lastGesture: String?,
    onToggleTracking: (Boolean) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val animPitch by animateFloatAsState(pitchDeg, YoinMotion.fastSpatialSpec(), label = "pitch")
    val animYaw by animateFloatAsState(yawDeg, YoinMotion.fastSpatialSpec(), label = "yaw")

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = ContinuousRoundedCornerShape(26.dp),
        color = scheme.surfaceContainerLow,
    ) {
        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(
                        text = stringResource(R.string.controls_head_tracking),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = String.format(Locale.US, "Pitch %+.0f°", animPitch),
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                        )
                        Text(
                            text = String.format(Locale.US, "Yaw %+.0f°", animYaw),
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                        )
                        if (lastGesture != null) {
                            Text(lastGesture, style = MaterialTheme.typography.bodySmall, color = scheme.primary)
                        }
                    }
                }
                Switch(checked = trackingEnabled, onCheckedChange = onToggleTracking)
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(104.dp)
                    .clip(ContinuousRoundedCornerShape(18.dp))
                    .background(scheme.surfaceContainer),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val r = minOf(size.width, size.height) * 0.36f
                    // Crosshair & horizon ring
                    drawCircle(scheme.outlineVariant.copy(alpha = 0.45f), radius = r, center = Offset(cx, cy), style = Stroke(2.dp.toPx()))
                    drawLine(scheme.outlineVariant.copy(alpha = 0.3f), Offset(cx - r * 1.6f, cy), Offset(cx + r * 1.6f, cy), 1.dp.toPx())
                    drawLine(scheme.outlineVariant.copy(alpha = 0.3f), Offset(cx, cy - r * 1.1f), Offset(cx, cy + r * 1.1f), 1.dp.toPx())
                    // Live head reticle
                    val dx = (animYaw / 90f).coerceIn(-1f, 1f) * r * 1.1f
                    val dy = (-animPitch / 90f).coerceIn(-1f, 1f) * r * 0.85f
                    drawCircle(
                        color = if (trackingEnabled) scheme.primary else scheme.outline,
                        radius = 10.dp.toPx(),
                        center = Offset(cx + dx, cy + dy),
                    )
                    drawCircle(
                        color = scheme.surfaceContainerLowest,
                        radius = 4.dp.toPx(),
                        center = Offset(cx + dx, cy + dy),
                    )
                }
            }
        }
    }
}

@Composable
private fun CycleMaskCard(mask: Int, onToggleBit: (Int) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val items = listOf(
        0 to stringResource(R.string.mode_off),
        1 to stringResource(R.string.mode_anc_short),
        2 to stringResource(R.string.mode_transparency_short),
        3 to stringResource(R.string.mode_adaptive),
    )
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = ContinuousRoundedCornerShape(22.dp),
        color = scheme.surfaceContainer,
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = stringResource(R.string.controls_cycle_modes),
                style = MaterialTheme.typography.labelLarge,
                color = scheme.onSurfaceVariant,
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items.forEach { (bit, label) ->
                    val on = (mask and (1 shl bit)) != 0
                    Surface(
                        modifier = Modifier.weight(1f).clip(CircleShape).clickable { onToggleBit(bit) },
                        shape = CircleShape,
                        color = if (on) scheme.primaryContainer else scheme.surfaceContainerHigh,
                    ) {
                        Box(modifier = Modifier.padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (on) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun SubPageHeader(title: String, onBack: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        IconButton(
            onClick = onBack,
            modifier = Modifier.size(44.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainer),
        ) {
            Icon(
                imageVector = YoinSymbols.Back,
                contentDescription = stringResource(R.string.back),
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(20.dp),
            )
        }
        Text(text = title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
internal fun SwitchCardRow(
    title: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    subtitle: String? = null,
) {
    Surface(
        modifier = Modifier.fillMaxWidth().clip(ContinuousRoundedCornerShape(20.dp)).clickable { onChange(!checked) },
        shape = ContinuousRoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                if (subtitle != null) {
                    Text(text = subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Switch(checked = checked, onCheckedChange = onChange)
        }
    }
}

@Composable
internal fun SegmentedSettingCard(
    title: String,
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = ContinuousRoundedCornerShape(22.dp),
        color = scheme.surfaceContainer,
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(text = title, style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
            ) {
                options.forEachIndexed { idx, label ->
                    val checked = idx == selectedIndex
                    val shapes = when (idx) {
                        0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                        options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                        else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                    }
                    ToggleButton(
                        checked = checked,
                        onCheckedChange = { onSelect(idx) },
                        shapes = shapes,
                        colors = ToggleButtonDefaults.toggleButtonColors(
                            containerColor = scheme.surfaceContainerHigh,
                            checkedContainerColor = scheme.primaryContainer,
                            checkedContentColor = scheme.onPrimaryContainer,
                        ),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                }
            }
        }
    }
}
