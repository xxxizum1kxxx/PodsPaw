package com.podspaw.feature.controls

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.gpo.yoin.symbols.YoinSymbols
import com.podspaw.R
import com.podspaw.data.PodsRepository
import com.podspaw.data.StemPressAction
import com.podspaw.feature.dashboard.SectionLabel
import com.podspaw.ui.components.readingWidth
import com.podspaw.ui.theme.ContinuousRoundedCornerShape

@Composable
fun ControlsScreen(onBack: () -> Unit) {
    val state by PodsRepository.state.collectAsState()
    val c = state.controls
    var renameInput by remember(state.deviceName) { mutableStateOf(state.deviceName) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .readingWidth(max = 760.dp),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        item {
            SubPageHeader(title = stringResource(R.string.entry_controls), onBack = onBack)
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionLabel(stringResource(R.string.controls_rename))
                Surface(
                    shape = ContinuousRoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedTextField(
                            value = renameInput,
                            onValueChange = { renameInput = it },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        FilledTonalButton(onClick = { PodsRepository.renameDevice(renameInput) }) {
                            Text(stringResource(R.string.controls_save))
                        }
                    }
                }
            }
        }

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
            }
        }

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
                    title = stringResource(R.string.controls_head_tracking),
                    checked = c.headTrackingEnabled,
                    onChange = { v -> PodsRepository.updateControls { it.copy(headTrackingEnabled = v) } },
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
internal fun SubPageHeader(title: String, onBack: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        IconButton(
            onClick = onBack,
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainer),
        ) {
            Icon(
                imageVector = YoinSymbols.Back,
                contentDescription = stringResource(R.string.back),
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(20.dp),
            )
        }
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold,
        )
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
        modifier = Modifier
            .fillMaxWidth()
            .clip(ContinuousRoundedCornerShape(20.dp))
            .clickable { onChange(!checked) },
        shape = ContinuousRoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                )
                if (subtitle != null) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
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
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = scheme.onSurfaceVariant,
            )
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
