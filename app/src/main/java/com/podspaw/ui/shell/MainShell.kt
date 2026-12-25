package com.podspaw.ui.shell

import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gpo.yoin.symbols.YoinSymbols
import com.podspaw.R
import com.podspaw.feature.controls.ControlsScreen
import com.podspaw.feature.dashboard.DashboardScreen
import com.podspaw.feature.eq.AutoEqScreen
import com.podspaw.feature.hearing.HearingScreen
import com.podspaw.feature.onboarding.OnboardingScreen
import com.podspaw.feature.settings.SettingsScreen
import com.podspaw.ui.components.ExpressivePageBackground
import com.podspaw.ui.components.LocalBottomBarInset
import com.podspaw.ui.components.LocalSnackbarHost
import com.podspaw.ui.components.LocalToastScope
import com.podspaw.ui.components.SideRailRight
import com.podspaw.ui.components.SideRailWidthDp
import com.podspaw.ui.components.seam.seamBarSource
import com.podspaw.ui.components.useSideRail
import com.podspaw.ui.theme.BackMotionTokens
import com.podspaw.ui.theme.ContinuousRoundedCornerShape
import com.podspaw.ui.theme.YoinMotion
import com.podspaw.ui.theme.YoinMotionRole
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

enum class PodsTab(
    val labelRes: Int,
    val icon: ImageVector,
    val selectedIcon: ImageVector,
) {
    PODS(R.string.tab_pods, YoinSymbols.Paw, YoinSymbols.PawFilled),
    EQ(R.string.tab_eq, YoinSymbols.Equalizer, YoinSymbols.Equalizer),
    SETTINGS(R.string.tab_settings, YoinSymbols.Settings, YoinSymbols.Settings),
}

enum class SubDestination {
    NONE,
    CONTROLS,
    HEARING,
    ONBOARDING,
}

@Composable
fun MainShell(
    initialTab: PodsTab = PodsTab.PODS,
    initialSub: SubDestination = SubDestination.NONE,
) {
    var currentTab by rememberSaveable { mutableStateOf(initialTab) }
    var subDestination by rememberSaveable { mutableStateOf(initialSub) }
    val showSideRail = useSideRail()
    val railRight by SideRailRight.state.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val toastScope = rememberCoroutineScope()

    // Real AOSP-grade edge-swipe predictive back state for pushed sub-destinations
    var backProgress by remember { mutableFloatStateOf(0f) }
    var backEdge by remember { mutableStateOf(BackEventCompat.EDGE_LEFT) }
    val backSettle = remember { Animatable(0f) }

    PredictiveBackHandler(enabled = subDestination != SubDestination.NONE) { progressFlow ->
        try {
            progressFlow.collect { event ->
                backEdge = event.swipeEdge
                backProgress = YoinMotion.backGestureEasing.transform(event.progress)
            }
            backProgress = 0f
            subDestination = SubDestination.NONE
        } catch (_: CancellationException) {
            backSettle.snapTo(backProgress)
            backSettle.animateTo(0f, YoinMotion.predictiveBackSettleSpring()) {
                backProgress = value
            }
        }
    }

    CompositionLocalProvider(
        LocalSnackbarHost provides snackbarHostState,
        LocalToastScope provides toastScope,
    ) {
        ExpressivePageBackground(modifier = Modifier.fillMaxSize()) {
            Box(modifier = Modifier.fillMaxSize()) {
                val contentBlock: @Composable (Modifier) -> Unit = { mod ->
                    val bottomInset = if (showSideRail) 0.dp else 96.dp
                    CompositionLocalProvider(LocalBottomBarInset provides bottomInset) {
                        Box(modifier = mod) {
                            AnimatedContent(
                                targetState = currentTab,
                                transitionSpec = {
                                    YoinMotion.fadeIn(YoinMotionRole.Standard) togetherWith
                                        YoinMotion.fadeOut(YoinMotionRole.Standard)
                                },
                                label = "tabContent",
                            ) { tab ->
                                when (tab) {
                                    PodsTab.PODS -> DashboardScreen(
                                        onOpenEq = { currentTab = PodsTab.EQ },
                                        onOpenControls = { subDestination = SubDestination.CONTROLS },
                                        onOpenHearing = { subDestination = SubDestination.HEARING },
                                    )
                                    PodsTab.EQ -> AutoEqScreen()
                                    PodsTab.SETTINGS -> SettingsScreen(
                                        onOpenOnboarding = { subDestination = SubDestination.ONBOARDING },
                                    )
                                }
                            }
                        }
                    }
                }

                // Beneath layer (main tabs) with gentle parallax reveal during predictive back
                val beneathMod = if (subDestination != SubDestination.NONE && backProgress > 0f) {
                    Modifier.graphicsLayer {
                        val dir = if (backEdge == BackEventCompat.EDGE_LEFT) -1f else 1f
                        translationX = dir * (1f - backProgress) * 48.dp.toPx()
                        alpha = 0.72f + 0.28f * backProgress
                    }
                } else {
                    Modifier
                }

                if (showSideRail) {
                    Row(modifier = Modifier.fillMaxSize().then(beneathMod)) {
                        if (!railRight) {
                            PodsSideRail(currentTab = currentTab, onSelect = { currentTab = it })
                        }
                        contentBlock(Modifier.weight(1f).fillMaxHeight())
                        if (railRight) {
                            PodsSideRail(currentTab = currentTab, onSelect = { currentTab = it })
                        }
                    }
                } else {
                    Box(modifier = Modifier.fillMaxSize().then(beneathMod)) {
                        contentBlock(Modifier.fillMaxSize())
                        PodsFloatingNavBar(
                            currentTab = currentTab,
                            onSelect = { currentTab = it },
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .navigationBarsPadding()
                                .padding(horizontal = 24.dp, vertical = 12.dp),
                        )
                    }
                }

                // Pushed sub-destination layer with animated enter/exit AND live predictive-back transform
                AnimatedVisibility(
                    visible = subDestination != SubDestination.NONE,
                    enter = YoinMotion.fadeIn(YoinMotionRole.Expressive) +
                        YoinMotion.slideInHorizontally(YoinMotionRole.Expressive) { it / 4 },
                    exit = YoinMotion.fadeOut(YoinMotionRole.Expressive) +
                        YoinMotion.slideOutHorizontally(YoinMotionRole.Expressive) { it / 3 },
                ) {
                    val scale = 1f - backProgress * (1f - BackMotionTokens.PopPageScaleTarget)
                    val corner = BackMotionTokens.PopPageCornerRadius * backProgress
                    val shiftDir = if (backEdge == BackEventCompat.EDGE_LEFT) 1f else -1f
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                                translationX = shiftDir * backProgress * 42.dp.toPx()
                                clip = backProgress > 0.005f
                                shape = RoundedCornerShape(corner)
                            }
                            .background(MaterialTheme.colorScheme.surface),
                    ) {
                        when (subDestination) {
                            SubDestination.CONTROLS -> ControlsScreen(onBack = { subDestination = SubDestination.NONE })
                            SubDestination.HEARING -> HearingScreen(onBack = { subDestination = SubDestination.NONE })
                            SubDestination.ONBOARDING -> OnboardingScreen(onDone = { subDestination = SubDestination.NONE })
                            SubDestination.NONE -> Unit
                        }
                    }
                }

                // Root snackbar/toast host clearing the floating bar
                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(bottom = if (showSideRail) 20.dp else 92.dp, start = 16.dp, end = 16.dp),
                )
            }
        }
    }
}

/**
 * Authentic Yoin / PiliPaw shape-morphing floating navigation bar:
 * - Opaque flat surface with `seamBarSource` halftone dissolve feed.
 * - Animated horizontal label reveal (`expandHorizontally` / `shrinkHorizontally`).
 * - Spring press morph + tertiaryContainer press-bloom + haptic tick.
 */
@Composable
fun PodsFloatingNavBar(
    currentTab: PodsTab,
    onSelect: (PodsTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val barColor = MaterialTheme.colorScheme.surfaceContainerHigh
    val haptics = LocalHapticFeedback.current
    Surface(
        modifier = modifier
            .height(68.dp)
            .seamBarSource(MaterialTheme.shapes.extraLarge, barColor),
        shape = MaterialTheme.shapes.extraLarge,
        color = barColor,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            PodsTab.entries.forEach { tab ->
                MorphNavButton(
                    label = stringResource(tab.labelRes),
                    icon = tab.icon,
                    selectedIcon = tab.selectedIcon,
                    selected = tab == currentTab,
                    vertical = false,
                    height = 48.dp,
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        onSelect(tab)
                    },
                )
            }
        }
    }
}

@Composable
fun PodsSideRail(
    currentTab: PodsTab,
    onSelect: (PodsTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    Column(
        modifier = modifier
            .width(SideRailWidthDp.dp)
            .fillMaxHeight()
            .background(scheme.surfaceContainerLow)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(ContinuousRoundedCornerShape(14.dp))
                .background(scheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = YoinSymbols.PawFilled,
                contentDescription = stringResource(R.string.app_name),
                tint = scheme.onPrimaryContainer,
                modifier = Modifier.size(24.dp),
            )
        }
        Spacer(Modifier.height(12.dp))
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = scheme.surfaceContainerHigh,
            shadowElevation = 0.dp,
        ) {
            Column(
                modifier = Modifier.width(68.dp).padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                PodsTab.entries.forEach { tab ->
                    MorphNavButton(
                        label = stringResource(tab.labelRes),
                        icon = tab.icon,
                        selectedIcon = tab.selectedIcon,
                        selected = tab == currentTab,
                        vertical = true,
                        height = 52.dp,
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            onSelect(tab)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun MorphNavButton(
    label: String,
    icon: ImageVector,
    selectedIcon: ImageVector,
    selected: Boolean,
    vertical: Boolean,
    height: Dp,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val sel by animateFloatAsState(if (selected) 1f else 0f, YoinMotion.defaultEffectsSpec(), label = "sel")
    val pressTint by animateFloatAsState(if (pressed) 1f else 0f, YoinMotion.fastEffectsSpec(), label = "pressTint")
    val extraPad by animateDpAsState(if (pressed) 8.dp else 0.dp, YoinMotion.fastSpatialSpec(), label = "pressPad")
    val corner by animateDpAsState(
        targetValue = when {
            pressed -> 12.dp
            selected -> 16.dp
            else -> height / 2
        },
        animationSpec = YoinMotion.fastSpatialSpec(),
        label = "navCorner",
    )
    val colors = MaterialTheme.colorScheme
    val container = lerp(
        lerp(colors.surfaceContainerHighest, colors.primaryContainer, sel),
        colors.tertiaryContainer,
        pressTint,
    )
    val content = lerp(
        lerp(colors.onSurfaceVariant, colors.onPrimaryContainer, sel),
        colors.onTertiaryContainer,
        pressTint,
    )

    val baseMod = Modifier
        .clip(RoundedCornerShape(corner))
        .background(container)
        .clickable(interactionSource = interaction, indication = null, onClick = onClick)

    if (vertical) {
        Column(
            modifier = baseMod.width(height).padding(vertical = 12.dp + extraPad / 2),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                imageVector = if (selected) selectedIcon else icon,
                contentDescription = label,
                tint = content,
                modifier = Modifier.size(22.dp),
            )
            AnimatedVisibility(
                visible = selected,
                enter = fadeIn(YoinMotion.defaultEffectsSpec()) + expandVertically(YoinMotion.fastSpatialSpec()),
                exit = fadeOut(YoinMotion.fastEffectsSpec()) + shrinkVertically(YoinMotion.fastSpatialSpec()),
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = content,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    modifier = Modifier.padding(top = 3.dp),
                )
            }
        }
    } else {
        Row(
            modifier = baseMod.height(height).padding(horizontal = 16.dp + extraPad / 2),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = if (selected) selectedIcon else icon,
                contentDescription = label,
                tint = content,
                modifier = Modifier.size(22.dp),
            )
            AnimatedVisibility(
                visible = selected,
                enter = fadeIn(YoinMotion.defaultEffectsSpec()) + expandHorizontally(YoinMotion.fastSpatialSpec()),
                exit = fadeOut(YoinMotion.fastEffectsSpec()) + shrinkHorizontally(YoinMotion.fastSpatialSpec()),
            ) {
                Row {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge,
                        color = content,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
