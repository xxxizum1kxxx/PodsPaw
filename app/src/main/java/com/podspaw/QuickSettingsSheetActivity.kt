package com.podspaw

import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.podspaw.core.settings.AppSettings
import com.podspaw.data.PodsRepository
import com.podspaw.feature.dashboard.listeningModeButtonWeight
import com.podspaw.feature.dashboard.supportedListeningModes
import com.podspaw.protocol.ListeningMode
import com.podspaw.service.PodsService
import com.podspaw.ui.theme.ContinuousRoundedCornerShape
import com.podspaw.ui.theme.PodsTheme
import com.podspaw.ui.theme.YoinMotion
import com.podspaw.ui.theme.localizedBatterySummary
import com.podspaw.ui.theme.connectionLabel
import com.podspaw.ui.theme.localizedFriendlyName
import com.podspaw.ui.theme.nestedControlContainerColor
import com.podspaw.ui.theme.podsIsDark
import com.podspaw.ui.theme.withTabularFigures
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * Translucent, edge-to-edge Yoin quick-control floating sheet launched from the Quick Settings
 * tile or widget for 1-tap listening mode & Auto-EQ toggling without leaving the current app.
 */
class QuickSettingsSheetActivity : ComponentActivity() {

    private fun disableWindowTransition(opening: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val type = if (opening) OVERRIDE_TRANSITION_OPEN else OVERRIDE_TRANSITION_CLOSE
            overrideActivityTransition(type, 0, 0)
        } else {
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        disableWindowTransition(opening = true)
        enableEdgeToEdge()
        setContent {
            PodsTheme {
                val state by PodsRepository.state.collectAsState()
                val eqState by PodsRepository.autoEq.state.collectAsState()
                val scheme = MaterialTheme.colorScheme
                val density = LocalDensity.current
                val fallbackTravelPx = remember(density) { with(density) { 260.dp.toPx() } }
                val extraTravelPx = remember(density) { with(density) { 48.dp.toPx() } }
                val sheetProgress = remember { Animatable(0f) }
                val scrimProgress = remember { Animatable(0f) }
                var isDismissing by remember { mutableStateOf(false) }
                var sheetHeightPx by remember { mutableIntStateOf(0) }
                val scope = rememberCoroutineScope()

                LaunchedEffect(Unit) {
                    coroutineScope {
                        launch { sheetProgress.animateTo(1f, YoinMotion.sheetShowSpec()) }
                        launch { scrimProgress.animateTo(1f, YoinMotion.sheetScrimSpec()) }
                    }
                }

                fun dismissSheet() {
                    if (isDismissing) return
                    isDismissing = true
                    scope.launch {
                        coroutineScope {
                            launch { sheetProgress.animateTo(0f, YoinMotion.sheetHideSpec()) }
                            launch { scrimProgress.animateTo(0f, YoinMotion.sheetScrimSpec()) }
                        }
                        finish()
                        disableWindowTransition(opening = false)
                    }
                }

                BackHandler(enabled = !isDismissing) { dismissSheet() }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .drawBehind {
                            drawRect(Color.Black.copy(alpha = 0.42f * scrimProgress.value.coerceIn(0f, 1f)))
                        }
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { dismissSheet() }
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 24.dp),
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .onSizeChanged { sheetHeightPx = it.height }
                            .graphicsLayer {
                                val travel = (if (sheetHeightPx > 0) sheetHeightPx.toFloat() else fallbackTravelPx) + extraTravelPx
                                translationY = (1f - sheetProgress.value) * travel
                                alpha = (sheetProgress.value * 4f).coerceIn(0f, 1f)
                            }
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
                            val displayName = state.deviceName.ifBlank { stringResource(R.string.app_name) }
                            if (!state.isConnected) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = displayName,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Surface(shape = CircleShape, color = scheme.surfaceContainerHighest) {
                                        Text(
                                            text = stringResource(state.connectionLabel),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = scheme.onSurfaceVariant,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                        )
                                    }
                                }
                                val readOnly = state.dataOnly && state.links.position != com.podspaw.data.BudPosition.OUTSIDE
                                val readings = state.localizedBatterySummary()
                                if (readings.isNotBlank()) Text(readings, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    text = stringResource(when {
                                        readOnly -> R.string.take_out_for_audio
                                        state.dataOnly -> R.string.check_music_output
                                        else -> R.string.qs_disconnected_hint
                                    }),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = scheme.onSurfaceVariant,
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    if (!readOnly) FilledTonalButton(
                                        onClick = { PodsService.requestReconnect(this@QuickSettingsSheetActivity) },
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Text(
                                            text = stringResource(if (state.dataOnly) R.string.action_connect_audio else R.string.qs_action_reconnect),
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
                                            disableWindowTransition(opening = false)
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
                                        text = displayName,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    val batterySummary = state.localizedBatterySummary()
                                    if (batterySummary.isNotBlank()) {
                                        Surface(shape = CircleShape, color = scheme.surfaceContainerHighest) {
                                            Text(
                                                text = batterySummary,
                                                style = MaterialTheme.typography.labelSmall.withTabularFigures(),
                                                color = scheme.onSurfaceVariant,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                            )
                                        }
                                    }
                                }
                                val supportedModes = supportedListeningModes(
                                    capabilities = state.model.capabilities,
                                    allowOff = state.controls.allowOffListeningMode,
                                    currentMode = state.listeningMode,
                                )
                                if (supportedModes.isNotEmpty()) {
                                    val modes = supportedModes.map { mode ->
                                        val label = when (mode) {
                                            ListeningMode.OFF -> stringResource(R.string.mode_off)
                                            ListeningMode.TRANSPARENCY -> stringResource(R.string.mode_transparency_short)
                                            ListeningMode.ADAPTIVE -> stringResource(R.string.mode_adaptive)
                                            ListeningMode.ANC -> stringResource(R.string.mode_anc_short)
                                        }
                                        mode to label
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
                                    ) {
                                        val dark = podsIsDark()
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
                                                    containerColor = scheme.nestedControlContainerColor(dark),
                                                    contentColor = scheme.onSurfaceVariant,
                                                    checkedContainerColor = scheme.primary,
                                                    checkedContentColor = scheme.onPrimary,
                                                ),
                                                contentPadding = PaddingValues(horizontal = 4.dp),
                                                modifier = Modifier.weight(listeningModeButtonWeight(label)),
                                            ) {
                                                Text(
                                                    label,
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Medium,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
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
                                            text = eqState.activeProfile.localizedFriendlyName(),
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
                                            AppSettings.set(AppSettings.autoEqBypassed, !enabled)
                                            if (enabled && PodsRepository.autoEq.state.value.enabled) {
                                                AppSettings.set(AppSettings.autoEqEnabled, true)
                                            }
                                            PodsRepository.notifySettingsChanged()
                                        },
                                    )
                                }
                                if (state.isConnected && com.podspaw.protocol.Capability.CONVERSATION_AWARENESS in state.model.capabilities) {
                                    Spacer(Modifier.height(6.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = stringResource(R.string.toggle_conversation_awareness),
                                            style = MaterialTheme.typography.bodyMedium,
                                        )
                                        Switch(
                                            checked = state.conversationalAwareness,
                                            onCheckedChange = { enabled ->
                                                PodsRepository.setConversationalAwareness(enabled)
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
    }
}
