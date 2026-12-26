package com.podspaw

import android.content.Intent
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.FilledTonalButton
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
import com.podspaw.data.PodsRepository
import com.podspaw.protocol.ListeningMode
import com.podspaw.service.PodsService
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
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { finish() }
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 24.dp),
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = { /* Consume inner taps so only scrim taps dismiss. */ },
                            ),
                        shape = ContinuousRoundedCornerShape(28.dp),
                        color = scheme.surfaceContainerHigh,
                        tonalElevation = 0.dp,
                    ) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            if (!state.isConnected) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = state.deviceName,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Surface(shape = CircleShape, color = scheme.surfaceContainerHighest) {
                                        Text(
                                            text = stringResource(R.string.status_disconnected),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = scheme.onSurfaceVariant,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                        )
                                    }
                                }
                                Text(
                                    text = stringResource(R.string.qs_disconnected_hint),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = scheme.onSurfaceVariant,
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    FilledTonalButton(
                                        onClick = { PodsService.startIfNeeded(this@QuickSettingsSheetActivity) },
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Text(
                                            text = stringResource(R.string.qs_action_reconnect),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Button(
                                        onClick = {
                                            startActivity(
                                                Intent(
                                                    this@QuickSettingsSheetActivity,
                                                    MainActivity::class.java,
                                                ).addFlags(
                                                    Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP,
                                                ),
                                            )
                                            finish()
                                        },
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Text(
                                            text = stringResource(R.string.qs_action_open_app),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            } else {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = state.deviceName,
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
                                val modes = buildList {
                                    if (state.controls.allowOffListeningMode) {
                                        add(ListeningMode.OFF to stringResource(R.string.mode_off))
                                    }
                                    add(ListeningMode.TRANSPARENCY to stringResource(R.string.mode_transparency_short))
                                    add(ListeningMode.ADAPTIVE to stringResource(R.string.mode_adaptive))
                                    add(ListeningMode.ANC to stringResource(R.string.mode_anc_short))
                                }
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
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = eqState.activeProfile.targetCurve.displayName,
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                    Switch(
                                        checked = eqState.enabled && !eqState.bypassed,
                                        onCheckedChange = { PodsRepository.autoEq.toggleBypass() },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
