package com.podspaw

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.podspaw.core.settings.AppSettings
import com.podspaw.data.PodsRepository
import com.podspaw.protocol.ListeningMode
import com.podspaw.ui.theme.ContinuousRoundedCornerShape
import com.podspaw.ui.theme.PodsTheme

/**
 * Translucent, edge-to-edge Yoin quick-control floating sheet launched from the Quick Settings
 * tile or widget for 1-tap listening mode & Auto-EQ toggling without leaving the current app.
 */
class QuickSettingsSheetActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            PodsTheme {
                val state by PodsRepository.state.collectAsState()
                val eqState by PodsRepository.autoEq.state.collectAsState()
                val scheme = MaterialTheme.colorScheme

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable { finish() }
                        .padding(horizontal = 20.dp, vertical = 32.dp),
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = {},
                            ),
                        shape = ContinuousRoundedCornerShape(28.dp),
                        color = scheme.surfaceContainerHigh,
                        tonalElevation = 0.dp,
                    ) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = state.deviceName.ifBlank { stringResource(R.string.app_name) },
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                if (state.batterySummary.isNotBlank()) {
                                    Surface(shape = CircleShape, color = scheme.surfaceContainerHighest) {
                                        Text(
                                            text = state.batterySummary,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = scheme.onSurfaceVariant,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                        )
                                    }
                                }
                            }
                            val modes = listOf(
                                ListeningMode.OFF to stringResource(R.string.mode_off),
                                ListeningMode.TRANSPARENCY to stringResource(R.string.mode_transparency_short),
                                ListeningMode.ADAPTIVE to stringResource(R.string.mode_adaptive),
                                ListeningMode.ANC to stringResource(R.string.mode_anc_short),
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
                            ) {
                                modes.forEachIndexed { idx, (mode, label) ->
                                    val checked = state.listeningMode == mode
                                    ToggleButton(
                                        checked = checked,
                                        onCheckedChange = { PodsRepository.setListeningMode(mode) },
                                        shapes = when (idx) {
                                            0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                                            modes.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                                            else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                                        },
                                        colors = ToggleButtonDefaults.toggleButtonColors(
                                            containerColor = scheme.surfaceContainer,
                                            checkedContainerColor = scheme.primaryContainer,
                                            checkedContentColor = scheme.onPrimaryContainer,
                                        ),
                                        contentPadding = PaddingValues(horizontal = 4.dp),
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Text(
                                            label,
                                            style = MaterialTheme.typography.labelMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                            val isEqOn = eqState.enabled && !eqState.bypassed && !eqState.inCallBypass
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column {
                                    Text(
                                        text = eqState.activeProfile.targetCurve.displayName,
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                    if (eqState.inCallBypass) {
                                        Text(
                                            text = stringResource(R.string.eq_status_yielded_call),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = scheme.onSurfaceVariant,
                                        )
                                    }
                                }
                                Switch(
                                    checked = isEqOn,
                                    enabled = !eqState.inCallBypass,
                                    onCheckedChange = { enabled ->
                                        PodsRepository.autoEq.setQuickEnabled(enabled)
                                        if (enabled && PodsRepository.autoEq.state.value.enabled) {
                                            AppSettings.set(AppSettings.autoEqEnabled, true)
                                        }
                                        PodsRepository.notifySettingsChanged()
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
