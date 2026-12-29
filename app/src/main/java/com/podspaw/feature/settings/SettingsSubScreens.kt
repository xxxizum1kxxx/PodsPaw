package com.podspaw.feature.settings

import android.app.Activity
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.gpo.yoin.symbols.YoinSymbols
import com.podspaw.R
import com.podspaw.core.settings.AppSettings
import com.podspaw.data.DiagnosticsLog
import com.podspaw.data.PodsRepository
import com.podspaw.service.CompanionDeviceBridge
import com.podspaw.service.SystemAudioConnect
import com.podspaw.service.PodsService
import com.podspaw.ui.components.CalmSectionLabel
import com.podspaw.ui.components.CalmSubPageHeader
import com.podspaw.ui.components.GroupedActionRow
import com.podspaw.ui.components.GroupedRowGap
import com.podspaw.ui.components.GroupedSegmentedRow
import com.podspaw.ui.components.GroupedSliderRow
import com.podspaw.ui.components.GroupedSwitchRow
import com.podspaw.ui.components.SideRailRight
import com.podspaw.ui.components.WidthClass
import com.podspaw.ui.components.groupedRowShape
import com.podspaw.ui.components.isShortWindow
import com.podspaw.ui.components.readingWidth
import com.podspaw.ui.components.rememberToast
import com.podspaw.ui.components.seam.SeamTopPreference
import com.podspaw.ui.components.seam.SeamTopStyle
import com.podspaw.ui.components.seam.currentSeamTopStyle
import com.podspaw.ui.components.seam.seamViewport
import com.podspaw.ui.components.useSideRail
import com.podspaw.ui.components.widthClass
import com.podspaw.ui.shell.LocalPreviewPodsState
import com.podspaw.ui.shell.rememberPodsSlice
import com.podspaw.ui.theme.LocalPageBackdrop
import com.podspaw.ui.theme.MorphShape
import com.podspaw.ui.theme.ThemeSettings
import com.podspaw.ui.theme.YoinMotion
import com.podspaw.ui.theme.YoinMotionRole
import com.podspaw.ui.theme.cardContainerColor
import com.podspaw.ui.theme.podsIsDark
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@Composable
fun PlaybackSettingsScreen(onBack: () -> Unit) {
    val wc = widthClass()
    val shortWindow = isShortWindow()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val leftState = rememberLazyListState()
    val rightState = rememberLazyListState()
    val singleState = rememberLazyListState()

    if (wc == WidthClass.Expanded || shortWindow) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(horizontal = if (shortWindow) 16.dp else 24.dp),
        ) {
            CalmSubPageHeader(
                title = stringResource(R.string.settings_playback_title),
                onBack = onBack,
            )
            Row(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(if (shortWindow) 14.dp else 24.dp),
            ) {
                LazyColumn(
                    state = leftState,
                    modifier = Modifier.weight(1f).fillMaxHeight().seamViewport(leftState),
                    contentPadding = PaddingValues(top = 4.dp, bottom = navBottom + 28.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    item(key = "connection_wear") { ConnectionAndWearGroup() }
                }
                LazyColumn(
                    state = rightState,
                    modifier = Modifier.weight(1f).fillMaxHeight().seamViewport(rightState),
                    contentPadding = PaddingValues(top = 4.dp, bottom = navBottom + 28.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    item(key = "ca") { ConversationAwarenessGroup() }
                }
            }
        }
    } else {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .readingWidth(max = 760.dp)
                .statusBarsPadding(),
        ) {
            CalmSubPageHeader(
                title = stringResource(R.string.settings_playback_title),
                onBack = onBack,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            LazyColumn(
                state = singleState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .seamViewport(singleState),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = navBottom + 28.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                item(key = "connection_wear") { ConnectionAndWearGroup() }
                item(key = "ca") { ConversationAwarenessGroup() }
            }
        }
    }
}

@Composable
internal fun needsAudioAssociation(): Boolean {
    if (!SystemAudioConnect.requiresAssociation(Build.VERSION.SDK_INT) || LocalPreviewPodsState.current != null ||
        rememberPodsSlice { it.previewDemoMode }
    ) return false
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val last by AppSettings.lastDeviceAddress.state.collectAsState()
    val address = rememberPodsSlice { it.deviceAddress }?.takeIf { it.isNotBlank() } ?: last
    if (address.isBlank()) return false
    var missing by remember(context, address) { mutableStateOf(false) }
    LaunchedEffect(owner, context, address) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            missing = withContext(Dispatchers.IO) {
                CompanionDeviceBridge.isSupported(context) && !CompanionDeviceBridge.isAssociated(context, address)
            }
        }
    }
    return missing
}

@Composable
private fun ConnectionAndWearGroup() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val isPreview = LocalPreviewPodsState.current != null
    val toast = rememberToast()
    val autoConnect by AppSettings.autoConnectEnabled.state.collectAsState()
    val earPlayPause by AppSettings.earDetectionAutoPlayPause.state.collectAsState()
    val singleEar by AppSettings.resumeSingleEar.state.collectAsState()
    val lastDeviceAddress by AppSettings.lastDeviceAddress.state.collectAsState()
    val activeAddress = rememberPodsSlice { it.deviceAddress }
    val demo = rememberPodsSlice { it.previewDemoMode }
    val targetAddress = activeAddress?.takeIf { it.isNotBlank() } ?: lastDeviceAddress.takeIf { it.isNotBlank() }

    val cdmSupported = remember(context, isPreview, demo) {
        !demo && (isPreview || CompanionDeviceBridge.isSupported(context))
    }
    var cdmLinked by remember(context, targetAddress, isPreview, demo) {
        mutableStateOf(
            if (isPreview || demo) false else CompanionDeviceBridge.isAssociated(context, targetAddress),
        )
    }
    val linkedToast = stringResource(R.string.settings_companion_linked_toast)
    val noDeviceToast = stringResource(R.string.settings_companion_no_device_toast)
    val failedToast = stringResource(R.string.settings_companion_link_failed)
    val currentAddress by rememberUpdatedState(targetAddress)
    var requestedAddress by rememberSaveable { mutableStateOf<String?>(null) }

    fun refreshAssociation() {
        if (isPreview || PodsRepository.state.value.previewDemoMode || currentAddress != targetAddress) return
        cdmLinked = CompanionDeviceBridge.isAssociated(context, targetAddress)
        if (cdmLinked && targetAddress != null && requestedAddress == targetAddress) {
            requestedAddress = null
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                CompanionDeviceBridge.ensureObservingPresence(context, targetAddress)
            }
            toast(linkedToast)
        }
    }

    val cdmLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        if (result.resultCode != Activity.RESULT_OK) requestedAddress = null
        refreshAssociation()
    }

    DisposableEffect(lifecycleOwner, context, targetAddress, isPreview, demo) {
        if (isPreview || demo) return@DisposableEffect onDispose {}
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshAssociation()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val rowCount = if (cdmSupported) 4 else 3

    Column {
        CalmSectionLabel(stringResource(R.string.settings_connection_wear))
        Column(verticalArrangement = Arrangement.spacedBy(GroupedRowGap)) {
            GroupedSwitchRow(
                title = stringResource(R.string.settings_auto_connect),
                checked = autoConnect,
                enabled = !demo,
                onCheckedChange = { enabled ->
                    AppSettings.set(AppSettings.autoConnectEnabled, enabled)
                    PodsRepository.updateControls { it.copy(autoConnectHardwareEnabled = enabled) }
                    DiagnosticsLog.log("Settings", "Auto-connect → $enabled")
                    if (enabled) PodsService.startIfNeeded(context)
                    else CompanionDeviceBridge.ensureObservingPresence(context, targetAddress, enabled = false)
                },
                shape = groupedRowShape(0, rowCount),
            )
            if (cdmSupported) {
                GroupedActionRow(
                    title = stringResource(R.string.settings_companion_wakeup_title),
                    subtitle = stringResource(
                        if (cdmLinked) R.string.settings_companion_wakeup_sub_linked
                        else if (targetAddress != null && SystemAudioConnect.requiresAssociation(Build.VERSION.SDK_INT))
                            R.string.settings_companion_needed
                        else R.string.settings_companion_wakeup_sub_unlinked,
                    ),
                    value = if (cdmLinked) stringResource(R.string.settings_companion_linked) else null,
                    actionText = if (cdmLinked) null else stringResource(R.string.settings_companion_link_action),
                    onClick = if (cdmLinked) {
                        null
                    } else {
                        {
                            if (targetAddress.isNullOrBlank()) {
                                toast(noDeviceToast)
                            } else {
                                requestedAddress = targetAddress
                                CompanionDeviceBridge.requestAssociation(
                                    context = context,
                                    macAddress = targetAddress,
                                    onIntentSenderReady = { sender ->
                                        if (currentAddress != targetAddress ||
                                            PodsRepository.state.value.previewDemoMode
                                        ) return@requestAssociation
                                        runCatching {
                                            cdmLauncher.launch(IntentSenderRequest.Builder(sender).build())
                                        }.onFailure { t ->
                                            requestedAddress = null
                                            DiagnosticsLog.log("Companion", "CDM launch failed: ${t.javaClass.simpleName}")
                                            toast(failedToast)
                                        }
                                    },
                                    onAlreadyAssociated = ::refreshAssociation,
                                    onError = {
                                        if (requestedAddress == targetAddress && currentAddress == targetAddress) {
                                            requestedAddress = null
                                            DiagnosticsLog.log("Companion", "Association failed")
                                            toast(failedToast)
                                        }
                                    },
                                )
                            }
                        }
                    },
                    shape = groupedRowShape(1, rowCount),
                )
            }
            GroupedSwitchRow(
                title = stringResource(R.string.settings_ear_play_pause),
                checked = earPlayPause,
                enabled = !demo,
                onCheckedChange = { enabled ->
                    AppSettings.set(AppSettings.earDetectionAutoPlayPause, enabled)
                    PodsRepository.updateControls { it.copy(earDetectionHardwareEnabled = enabled) }
                    DiagnosticsLog.log("Settings", "Ear detection auto play/pause → $enabled")
                },
                shape = groupedRowShape(rowCount - 2, rowCount),
            )
            GroupedSwitchRow(
                title = stringResource(R.string.settings_resume_single_ear),
                subtitle = stringResource(
                    if (autoConnect && earPlayPause) R.string.settings_resume_single_ear_sub
                    else R.string.settings_resume_single_ear_requires,
                ),
                checked = autoConnect && earPlayPause && singleEar,
                enabled = !demo && autoConnect && earPlayPause,
                onCheckedChange = { enabled ->
                    AppSettings.set(AppSettings.resumeSingleEar, enabled)
                    DiagnosticsLog.log("Settings", "Resume after single-ear dock=$enabled")
                },
                shape = groupedRowShape(rowCount - 1, rowCount),
            )
        }
    }
}

@Composable
private fun ConversationAwarenessGroup() {
    val caPauseMusic by AppSettings.caPauseMusic.state.collectAsState()
    val caDuckMusic by AppSettings.caDuckMusic.state.collectAsState()
    val rows = if (caPauseMusic) 1 else if (caDuckMusic) 4 else 2
    val caRelativeVolume by AppSettings.caRelativeVolume.state.collectAsState()
    val caTargetVolume by AppSettings.caTargetVolumePercent.state.collectAsState()

    Column {
        CalmSectionLabel(stringResource(R.string.toggle_conversation_awareness))
        GroupedSwitchRow(
            title = stringResource(R.string.settings_ca_pause_music),
            checked = caPauseMusic,
            onCheckedChange = { enabled ->
                AppSettings.set(AppSettings.caPauseMusic, enabled)
                DiagnosticsLog.log("Settings", "CA pause music → $enabled")
            },
            shape = groupedRowShape(0, rows),
        )
        AnimatedVisibility(
            visible = !caPauseMusic,
            enter = expandVertically(YoinMotion.defaultSpatialSpec()) + fadeIn(YoinMotion.fastEffectsSpec()),
            exit = shrinkVertically(YoinMotion.defaultSpatialSpec()) + fadeOut(YoinMotion.fastEffectsSpec()),
        ) {
            GroupedSwitchRow(
                modifier = Modifier.padding(top = GroupedRowGap),
                title = stringResource(R.string.settings_ca_duck),
                subtitle = stringResource(R.string.settings_ca_duck_sub),
                checked = caDuckMusic,
                onCheckedChange = { enabled ->
                    AppSettings.set(AppSettings.caDuckMusic, enabled)
                    DiagnosticsLog.log("Settings", "CA system volume=$enabled")
                },
                shape = groupedRowShape(1, rows),
            )
        }
        AnimatedVisibility(
            visible = !caPauseMusic && caDuckMusic,
            enter = expandVertically(YoinMotion.defaultSpatialSpec()) + fadeIn(YoinMotion.fastEffectsSpec()),
            exit = shrinkVertically(YoinMotion.defaultSpatialSpec()) + fadeOut(YoinMotion.fastEffectsSpec()),
        ) {
            Column(
                modifier = Modifier.padding(top = GroupedRowGap),
                verticalArrangement = Arrangement.spacedBy(GroupedRowGap),
            ) {
                GroupedSwitchRow(
                    title = stringResource(R.string.settings_ca_relative_volume),
                    checked = caRelativeVolume,
                    onCheckedChange = { enabled ->
                        AppSettings.set(AppSettings.caRelativeVolume, enabled)
                    },
                    shape = groupedRowShape(2, 4),
                )
                GroupedSliderRow(
                    title = stringResource(R.string.settings_ca_target_volume),
                    valueLabel = "$caTargetVolume%",
                    value = caTargetVolume.toFloat(),
                    valueRange = 10f..85f,
                    onValueChange = { v ->
                        AppSettings.set(AppSettings.caTargetVolumePercent, v.roundToInt())
                    },
                    shape = groupedRowShape(3, 4),
                )
            }
        }
    }
}

@Composable
fun SystemSettingsScreen(onBack: () -> Unit) {
    val wc = widthClass()
    val shortWindow = isShortWindow()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val leftState = rememberLazyListState()
    val rightState = rememberLazyListState()
    val singleState = rememberLazyListState()

    if (wc == WidthClass.Expanded || shortWindow) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(horizontal = if (shortWindow) 16.dp else 24.dp),
        ) {
            CalmSubPageHeader(
                title = stringResource(R.string.settings_system_title),
                onBack = onBack,
            )
            Row(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(if (shortWindow) 14.dp else 24.dp),
            ) {
                LazyColumn(
                    state = leftState,
                    modifier = Modifier.weight(1f).fillMaxHeight().seamViewport(leftState),
                    contentPadding = PaddingValues(top = 4.dp, bottom = navBottom + 28.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    item(key = "status_notif") { StatusNotificationsGroup() }
                    item(key = "battery_alerts") { BatteryAlertsGroup() }
                }
                LazyColumn(
                    state = rightState,
                    modifier = Modifier.weight(1f).fillMaxHeight().seamViewport(rightState),
                    contentPadding = PaddingValues(top = 4.dp, bottom = navBottom + 28.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    item(key = "qs_widgets") { QuickSettingsAndWidgetsGroup() }
                }
            }
        }
    } else {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .readingWidth(max = 760.dp)
                .statusBarsPadding(),
        ) {
            CalmSubPageHeader(
                title = stringResource(R.string.settings_system_title),
                onBack = onBack,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            LazyColumn(
                state = singleState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .seamViewport(singleState),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = navBottom + 28.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                item(key = "status_notif") { StatusNotificationsGroup() }
                item(key = "battery_alerts") { BatteryAlertsGroup() }
                item(key = "qs_widgets") { QuickSettingsAndWidgetsGroup() }
            }
        }
    }
}

@Composable
private fun StatusNotificationsGroup() {
    val notifLive by AppSettings.liveNotificationEnabled.state.collectAsState()
    val notifActions by AppSettings.liveNotificationActions.state.collectAsState()
    val notifStandby by AppSettings.silentStandbyMonitor.state.collectAsState()

    Column {
        CalmSectionLabel(stringResource(R.string.settings_status_notifications))
        Column(verticalArrangement = Arrangement.spacedBy(GroupedRowGap)) {
            GroupedSwitchRow(
                title = stringResource(R.string.settings_notif_live),
                checked = notifLive,
                onCheckedChange = {
                    AppSettings.set(AppSettings.liveNotificationEnabled, it)
                    PodsRepository.notifySettingsChanged()
                },
                shape = groupedRowShape(0, 3),
            )
            GroupedSwitchRow(
                title = stringResource(R.string.settings_notif_actions),
                checked = notifActions,
                enabled = notifLive,
                onCheckedChange = {
                    AppSettings.set(AppSettings.liveNotificationActions, it)
                    PodsRepository.notifySettingsChanged()
                },
                shape = groupedRowShape(1, 3),
            )
            GroupedSwitchRow(
                title = stringResource(R.string.settings_notif_standby),
                checked = notifStandby,
                onCheckedChange = {
                    AppSettings.set(AppSettings.silentStandbyMonitor, it)
                    PodsRepository.notifySettingsChanged()
                },
                shape = groupedRowShape(2, 3),
            )
        }
    }
}

@Composable
private fun BatteryAlertsGroup() {
    val notifBattery by AppSettings.lowBatteryAlertEnabled.state.collectAsState()
    val threshold by AppSettings.lowBatteryThreshold.state.collectAsState()

    Column {
        CalmSectionLabel(stringResource(R.string.settings_battery_alerts))
        GroupedSwitchRow(
            title = stringResource(R.string.settings_notif_low_battery),
            checked = notifBattery,
            onCheckedChange = {
                AppSettings.set(AppSettings.lowBatteryAlertEnabled, it)
                PodsRepository.notifySettingsChanged()
            },
            shape = groupedRowShape(0, if (notifBattery) 2 else 1),
        )
        AnimatedVisibility(
            visible = notifBattery,
            enter = expandVertically(YoinMotion.defaultSpatialSpec()) + fadeIn(YoinMotion.fastEffectsSpec()),
            exit = shrinkVertically(YoinMotion.defaultSpatialSpec()) + fadeOut(YoinMotion.fastEffectsSpec()),
        ) {
            Column(modifier = Modifier.padding(top = GroupedRowGap)) {
                GroupedSliderRow(
                    title = stringResource(R.string.settings_low_battery_threshold),
                    valueLabel = "$threshold%",
                    value = threshold.toFloat(),
                    valueRange = 10f..35f,
                    onValueChange = { raw ->
                        val snapped = ((raw / 5f).roundToInt() * 5).coerceIn(10, 35)
                        if (snapped != threshold) {
                            AppSettings.set(AppSettings.lowBatteryThreshold, snapped)
                            PodsRepository.notifySettingsChanged()
                        }
                    },
                    shape = groupedRowShape(1, 2),
                )
            }
        }
    }
}

@Composable
private fun QuickSettingsAndWidgetsGroup() {
    val qsClickBehavior by AppSettings.qsClickBehavior.state.collectAsState()
    val widgetMobileBattery by AppSettings.widgetMobileBatteryEnabled.state.collectAsState()

    Column {
        CalmSectionLabel(stringResource(R.string.settings_qs_widgets))
        Column(verticalArrangement = Arrangement.spacedBy(GroupedRowGap)) {
            GroupedSegmentedRow(
                title = stringResource(R.string.settings_qs_click),
                options = listOf(
                    stringResource(R.string.settings_qs_cycle),
                    stringResource(R.string.settings_qs_sheet),
                ),
                selectedIndex = if (qsClickBehavior == "sheet") 1 else 0,
                onSelect = { idx ->
                    AppSettings.set(AppSettings.qsClickBehavior, if (idx == 1) "sheet" else "cycle")
                },
                shape = groupedRowShape(0, 2),
            )
            GroupedSwitchRow(
                title = stringResource(R.string.settings_widget_phone_battery),
                checked = widgetMobileBattery,
                onCheckedChange = { enabled ->
                    AppSettings.set(AppSettings.widgetMobileBatteryEnabled, enabled)
                    PodsRepository.notifySettingsChanged()
                },
                shape = groupedRowShape(1, 2),
            )
        }
    }
}

@Composable
fun AppearanceSettingsScreen(onBack: () -> Unit) {
    val wc = widthClass()
    val shortWindow = isShortWindow()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val leftState = rememberLazyListState()
    val rightState = rememberLazyListState()
    val singleState = rememberLazyListState()

    if (wc == WidthClass.Expanded || shortWindow) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(horizontal = if (shortWindow) 16.dp else 24.dp),
        ) {
            CalmSubPageHeader(
                title = stringResource(R.string.settings_appearance),
                onBack = onBack,
            )
            Row(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(if (shortWindow) 14.dp else 24.dp),
            ) {
                LazyColumn(
                    state = leftState,
                    modifier = Modifier.weight(1f).fillMaxHeight().seamViewport(leftState),
                    contentPadding = PaddingValues(top = 4.dp, bottom = navBottom + 28.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    item(key = "theme_color") { ThemeAndColorGroup() }
                }
                LazyColumn(
                    state = rightState,
                    modifier = Modifier.weight(1f).fillMaxHeight().seamViewport(rightState),
                    contentPadding = PaddingValues(top = 4.dp, bottom = navBottom + 28.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    item(key = "effects_layout") { EffectsAndLayoutGroup() }
                }
            }
        }
    } else {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .readingWidth(max = 760.dp)
                .statusBarsPadding(),
        ) {
            CalmSubPageHeader(
                title = stringResource(R.string.settings_appearance),
                onBack = onBack,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            LazyColumn(
                state = singleState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .seamViewport(singleState),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = navBottom + 28.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                item(key = "theme_color") { ThemeAndColorGroup() }
                item(key = "effects_layout") { EffectsAndLayoutGroup() }
            }
        }
    }
}

@Composable
private fun ThemeAndColorGroup() {
    val haptics = LocalHapticFeedback.current
    val themeMode by AppSettings.themeMode.state.collectAsState()
    val dynamicColor by AppSettings.dynamicColor.state.collectAsState()
    val seedColor by AppSettings.seedColor.state.collectAsState()
    val colorStyle by ThemeSettings.colorStyle.state.collectAsState()

    Column {
        CalmSectionLabel(stringResource(R.string.settings_theme_color))
        Column(verticalArrangement = Arrangement.spacedBy(GroupedRowGap)) {
            GroupedSegmentedRow(
                title = stringResource(R.string.settings_theme_mode),
                options = listOf(
                    stringResource(R.string.settings_theme_system),
                    stringResource(R.string.settings_theme_light),
                    stringResource(R.string.settings_theme_dark),
                ),
                selectedIndex = themeMode,
                onSelect = { AppSettings.set(AppSettings.themeMode, it) },
                shape = groupedRowShape(0, 4),
            )
            GroupedSwitchRow(
                title = stringResource(R.string.settings_dynamic_color),
                checked = dynamicColor,
                onCheckedChange = { AppSettings.set(AppSettings.dynamicColor, it) },
                shape = groupedRowShape(1, 4),
            )
            GroupedSegmentedRow(
                title = stringResource(R.string.settings_color_style),
                subtitle = stringResource(R.string.settings_color_style_sub),
                options = listOf(
                    stringResource(R.string.settings_style_expressive),
                    stringResource(R.string.settings_style_system),
                ),
                selectedIndex = colorStyle,
                onSelect = { AppSettings.set(ThemeSettings.colorStyle, it) },
                shape = groupedRowShape(2, 4),
            )
            val dark = LocalPageBackdrop.current?.dark ?: podsIsDark()
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = groupedRowShape(3, 4),
                color = MaterialTheme.colorScheme.cardContainerColor(dark),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.settings_seed_palette),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        if (dynamicColor) {
                            Text(
                                text = stringResource(R.string.settings_seed_overridden),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(ThemeSettings.presetSeeds) { colorInt ->
                            val selected = seedColor == colorInt && !dynamicColor
                            MorphSeedSwatch(
                                color = Color(colorInt),
                                selected = selected,
                                muted = dynamicColor,
                                onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                    AppSettings.set(AppSettings.dynamicColor, false)
                                    AppSettings.set(AppSettings.seedColor, colorInt)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EffectsAndLayoutGroup() {
    val haptics = LocalHapticFeedback.current
    val showSideRail = useSideRail()
    val ancAuraTint by AppSettings.ancAuraTint.state.collectAsState()
    val hapticFeedback by AppSettings.hapticFeedbackEnabled.state.collectAsState()
    val railRight by SideRailRight.state.collectAsState()
    val seamStyle = currentSeamTopStyle()
    val totalRows = if (showSideRail) 4 else 3

    Column {
        CalmSectionLabel(stringResource(R.string.settings_effects_layout))
        Column(verticalArrangement = Arrangement.spacedBy(GroupedRowGap)) {
            GroupedSwitchRow(
                title = stringResource(R.string.settings_anc_aura),
                checked = ancAuraTint,
                onCheckedChange = { AppSettings.set(AppSettings.ancAuraTint, it) },
                shape = groupedRowShape(0, totalRows),
            )
            GroupedSwitchRow(
                title = stringResource(R.string.settings_haptic_feedback),
                subtitle = stringResource(R.string.settings_haptic_feedback_sub),
                checked = hapticFeedback,
                onCheckedChange = { enabled ->
                    AppSettings.set(AppSettings.hapticFeedbackEnabled, enabled)
                    if (enabled) {
                        haptics.performHapticFeedback(HapticFeedbackType.ToggleOn)
                    }
                },
                shape = groupedRowShape(1, totalRows),
            )
            GroupedSegmentedRow(
                title = stringResource(R.string.settings_seam_style),
                options = listOf(
                    stringResource(R.string.seam_tide),
                    stringResource(R.string.seam_dots),
                    stringResource(R.string.seam_cookie),
                ),
                selectedIndex = SeamTopStyle.entries.indexOf(seamStyle).coerceAtLeast(0),
                onSelect = { idx -> SeamTopPreference.select(SeamTopStyle.entries[idx]) },
                shape = groupedRowShape(2, totalRows),
            )
            if (showSideRail) {
                GroupedSwitchRow(
                    title = stringResource(R.string.settings_rail_right),
                    checked = railRight,
                    onCheckedChange = { AppSettings.set(SideRailRight, it) },
                    shape = groupedRowShape(3, totalRows),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun MorphSeedSwatch(
    color: Color,
    selected: Boolean,
    muted: Boolean,
    onClick: () -> Unit,
) {
    val progress by animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = YoinMotion.defaultSpatialSpec(role = YoinMotionRole.Expressive),
        label = "seedMorph",
    )
    val swatchAlpha by animateFloatAsState(
        targetValue = if (muted) 0.42f else 1f,
        animationSpec = YoinMotion.fastEffectsSpec(),
        label = "seedMutedAlpha",
    )
    val morph = remember { Morph(MaterialShapes.Circle, MaterialShapes.Cookie9Sided) }
    val shape = remember(morph, progress) { MorphShape(morph, progress.coerceIn(0f, 1f)) }
    Box(
        modifier = Modifier
            .size(40.dp)
            .graphicsLayer {
                rotationZ = progress * 40f
                alpha = swatchAlpha
            }
            .clip(shape)
            .background(color)
            .clickable(onClick = onClick)
            .semantics {
                role = Role.RadioButton
                this.selected = selected
            },
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Icon(
                imageVector = YoinSymbols.Check,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(18.dp).graphicsLayer { rotationZ = -progress * 40f },
            )
        }
    }
}
