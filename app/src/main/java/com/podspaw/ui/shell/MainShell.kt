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
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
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
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph
import com.gpo.yoin.symbols.YoinSymbols
import com.podspaw.R
import com.podspaw.audio.engine.AutoEqUiState
import com.podspaw.core.settings.AppSettings
import com.podspaw.data.PodsRepository
import com.podspaw.data.PodsUiState
import com.podspaw.feature.controls.CallsAndMicScreen
import com.podspaw.feature.controls.ControlsScreen
import com.podspaw.feature.controls.HeadTrackingScreen
import com.podspaw.feature.controls.StemTimingScreen
import com.podspaw.feature.dashboard.DashboardScreen
import com.podspaw.feature.eq.AutoEqScreen
import com.podspaw.feature.onboarding.OnboardingScreen
import com.podspaw.feature.settings.AdvancedDiagnosticsScreen
import com.podspaw.feature.settings.AppearanceSettingsScreen
import com.podspaw.feature.settings.PlaybackSettingsScreen
import com.podspaw.feature.settings.SettingsScreen
import com.podspaw.feature.settings.SystemSettingsScreen
import com.podspaw.ui.components.ExpressivePageBackground
import com.podspaw.ui.components.LocalBottomBarInset
import com.podspaw.ui.components.LocalSnackbarHost
import com.podspaw.ui.components.LocalToastScope
import com.podspaw.ui.components.SideRailRight
import com.podspaw.ui.components.SideRailWidthDp
import com.podspaw.ui.components.centered
import com.podspaw.ui.components.isShortWindow
import com.podspaw.ui.components.seam.ProvideSeamBarField
import com.podspaw.ui.components.seam.SeamBarFieldShown
import com.podspaw.ui.components.seam.seamBarSource
import com.podspaw.ui.components.useSideRail
import com.podspaw.ui.theme.BackMotionTokens
import com.podspaw.ui.theme.LocalPageBackdrop
import com.podspaw.ui.theme.MorphShape
import com.podspaw.ui.theme.PageBackdrop
import com.podspaw.ui.theme.YoinMotion
import com.podspaw.ui.theme.YoinMotionRole
import com.podspaw.ui.theme.cardBorderColor
import com.podspaw.ui.theme.cardContainerColor
import com.podspaw.ui.theme.modeTintedBackdrop
import com.podspaw.ui.theme.podsIsDark
import com.podspaw.ui.theme.rememberRichHaptics
import com.podspaw.ui.theme.subPageBackgroundColor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** Optional override for deterministic Connected/Disconnected @Preview rendering. */
val LocalPreviewPodsState = staticCompositionLocalOf<PodsUiState?> { null }

/** Optional override for deterministic Auto-EQ @Preview rendering. */
val LocalPreviewAutoEqState = staticCompositionLocalOf<AutoEqUiState?> { null }

/** Optional override for deterministic Simple/Pro Auto-EQ @Preview rendering. */
val LocalPreviewAutoEqProMode = staticCompositionLocalOf<Boolean?> { null }

/**
 * Projects a [StateFlow] into a deduplicated slice [Flow] that emits only when
 * the selected slice value changes by structural equality.
 */
fun <S, T> StateFlow<S>.selectDistinct(selector: (S) -> T): Flow<T> =
    map(selector).distinctUntilChanged()

/**
 * Collects a deduplicated slice of [PodsRepository.state] using a `remember`ed
 * `map(selector).distinctUntilChanged()` pipeline seeded with the current snapshot
 * so the first frame renders without blank state.
 */
@Composable
fun <T> rememberPodsSlice(selector: (PodsUiState) -> T): T {
    val preview = LocalPreviewPodsState.current
    return if (preview != null) {
        selector(preview)
    } else {
        val initial = remember(selector) { selector(PodsRepository.state.value) }
        val flow = remember(selector) { PodsRepository.state.selectDistinct(selector) }
        flow.collectAsState(initial = initial).value
    }
}

/**
 * Collects a deduplicated slice of [PodsRepository.autoEq] state using a `remember`ed
 * `map(selector).distinctUntilChanged()` pipeline seeded with the current snapshot.
 */
@Composable
fun <T> rememberAutoEqSlice(selector: (AutoEqUiState) -> T): T {
    val preview = LocalPreviewAutoEqState.current
    return if (preview != null) {
        selector(preview)
    } else {
        val initial = remember(selector) { selector(PodsRepository.autoEq.state.value) }
        val flow = remember(selector) { PodsRepository.autoEq.state.selectDistinct(selector) }
        flow.collectAsState(initial = initial).value
    }
}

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
    HEAD_TRACKING,
    STEM_TIMING,
    CALLS_AND_MIC,
    ONBOARDING,
    SETTINGS_PLAYBACK,
    SETTINGS_SYSTEM,
    SETTINGS_APPEARANCE,
    ADVANCED_DIAGNOSTICS,
}

internal fun pushSubDestination(
    stack: List<SubDestination>,
    destination: SubDestination,
): List<SubDestination> {
    if (destination == SubDestination.NONE) return stack
    if (stack.lastOrNull() == destination) return stack
    return stack + destination
}

internal fun popSubDestination(stack: List<SubDestination>): List<SubDestination> =
    if (stack.isEmpty()) stack else stack.dropLast(1)

private val SubDestinationStackSaver = listSaver<List<SubDestination>, String>(
    save = { list -> list.map { it.name } },
    restore = { names ->
        names.mapNotNull { name ->
            runCatching { SubDestination.valueOf(name) }.getOrNull()
                ?.takeIf { it != SubDestination.NONE }
        }
    },
)

private class NavTransitionState(
    var lastSize: Int,
    var lastNonEmptySub: SubDestination,
)

@Composable
fun MainShell(
    initialTab: PodsTab = PodsTab.PODS,
    initialSub: SubDestination = SubDestination.NONE,
    initialStack: List<SubDestination> = emptyList(),
) {
    val seedStack = remember(initialSub, initialStack) {
        if (initialStack.isNotEmpty()) {
            initialStack.filter { it != SubDestination.NONE }
        } else if (initialSub != SubDestination.NONE) {
            listOf(initialSub)
        } else {
            emptyList()
        }
    }
    var currentTab by rememberSaveable { mutableStateOf(initialTab) }
    var navStack by rememberSaveable(stateSaver = SubDestinationStackSaver) {
        mutableStateOf(seedStack)
    }
    val navTransition = remember {
        NavTransitionState(
            lastSize = seedStack.size,
            lastNonEmptySub = seedStack.lastOrNull() ?: SubDestination.NONE,
        )
    }
    val topSub = navStack.lastOrNull() ?: SubDestination.NONE
    if (topSub != SubDestination.NONE) {
        navTransition.lastNonEmptySub = topSub
    }
    val isPopping = navStack.size < navTransition.lastSize
    navTransition.lastSize = navStack.size
    val displayedSub = if (topSub != SubDestination.NONE) topSub else navTransition.lastNonEmptySub

    val pushSub: (SubDestination) -> Unit = { dest ->
        val next = pushSubDestination(navStack, dest)
        if (next != navStack) {
            navStack = next
        }
    }
    val popSub: () -> Unit = {
        if (navStack.isNotEmpty()) {
            navStack = popSubDestination(navStack)
        }
    }

    val showSideRail = useSideRail()
    val shortWindow = isShortWindow()
    val railRight by SideRailRight.state.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val toastScope = rememberCoroutineScope()
    val richHaptics = rememberRichHaptics()
    val onboardingCompleted by AppSettings.onboardingCompleted.state.collectAsState()
    val ancAuraTint by AppSettings.ancAuraTint.state.collectAsState()
    val modeAuraState = rememberPodsSlice { it.isConnected to it.listeningMode }
    val scheme = MaterialTheme.colorScheme
    val dark = LocalPageBackdrop.current?.dark ?: podsIsDark()
    val baseBackdrop = LocalPageBackdrop.current ?: PageBackdrop(
        base = scheme.primary,
        accent = scheme.tertiary,
        surfaceContainer = scheme.surfaceContainer,
        surface = scheme.surface,
        dark = dark,
    )
    val tintedBackdrop = remember(
        baseBackdrop,
        modeAuraState.first,
        modeAuraState.second,
        ancAuraTint,
        scheme.outline,
        scheme.outlineVariant,
        scheme.surfaceContainerLow,
    ) {
        modeTintedBackdrop(
            baseBackdrop = baseBackdrop,
            listeningMode = modeAuraState.second,
            connected = modeAuraState.first,
            ancAuraTint = ancAuraTint,
            scheme = scheme,
        )
    }

    // Real AOSP-grade edge-swipe predictive back state for pushed sub-destinations
    var backProgress by remember { mutableFloatStateOf(0f) }
    var backEdge by remember { mutableStateOf(BackEventCompat.EDGE_LEFT) }
    val backSettle = remember { Animatable(0f) }
    val canDismissSub = navStack.isNotEmpty() &&
        (topSub != SubDestination.ONBOARDING || onboardingCompleted)

    PredictiveBackHandler(enabled = canDismissSub) { progressFlow ->
        try {
            progressFlow.collect { event ->
                backEdge = event.swipeEdge
                backProgress = YoinMotion.backGestureEasing.transform(event.progress)
            }
            backProgress = 0f
            popSub()
            richHaptics.pageExit()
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
        LocalPageBackdrop provides tintedBackdrop,
    ) {
        ProvideSeamBarField {
            SeamBarFieldShown(shown = !showSideRail && navStack.isEmpty())
            ExpressivePageBackground(modifier = Modifier.fillMaxSize()) {
                val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                Box(modifier = Modifier.fillMaxSize()) {
                    val contentBlock: @Composable (Modifier) -> Unit = { mod ->
                        val bottomInset = when {
                            showSideRail -> navBottom
                            shortWindow -> navBottom + 76.dp
                            else -> navBottom + 96.dp
                        }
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
                                            onOpenEq = {
                                                richHaptics.pageEnter()
                                                currentTab = PodsTab.EQ
                                            },
                                            onOpenControls = {
                                                richHaptics.pageEnter()
                                                pushSub(SubDestination.CONTROLS)
                                            },
                                        )
                                        PodsTab.EQ -> AutoEqScreen()
                                        PodsTab.SETTINGS -> SettingsScreen(
                                            onOpenPlayback = {
                                                richHaptics.pageEnter()
                                                pushSub(SubDestination.SETTINGS_PLAYBACK)
                                            },
                                            onOpenSystem = {
                                                richHaptics.pageEnter()
                                                pushSub(SubDestination.SETTINGS_SYSTEM)
                                            },
                                            onOpenAppearance = {
                                                richHaptics.pageEnter()
                                                pushSub(SubDestination.SETTINGS_APPEARANCE)
                                            },
                                            onOpenOnboarding = {
                                                richHaptics.pageEnter()
                                                pushSub(SubDestination.ONBOARDING)
                                            },
                                            onOpenAdvancedDiagnostics = {
                                                richHaptics.pageEnter()
                                                pushSub(SubDestination.ADVANCED_DIAGNOSTICS)
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    val beneathParallaxMod: Modifier = Modifier.graphicsLayer {
                        val dir = if (backEdge == BackEventCompat.EDGE_LEFT) -1f else 1f
                        translationX = dir * (1f - backProgress) * 48.dp.toPx()
                        alpha = 0.72f + 0.28f * backProgress
                    }

                    // Beneath layer (main tabs) with gentle parallax reveal during predictive back from depth 1
                    val beneathMod = if (navStack.size == 1 && backProgress > 0f) {
                        beneathParallaxMod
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
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .fillMaxWidth()
                                    .background(
                                        Brush.verticalGradient(
                                            colors = listOf(
                                                Color.Transparent,
                                                MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                                                MaterialTheme.colorScheme.surface,
                                            ),
                                        ),
                                    )
                                    .height(navBottom + if (shortWindow) 72.dp else 92.dp),
                            )
                            PodsFloatingNavBar(
                                currentTab = currentTab,
                                compactBar = shortWindow,
                                onSelect = { currentTab = it },
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .navigationBarsPadding()
                                    .padding(
                                        horizontal = 24.dp,
                                        vertical = if (shortWindow) 8.dp else 12.dp,
                                    ),
                            )
                        }
                    }

                    // Pushed sub-destination layer with animated enter/exit AND live predictive-back transform
                    AnimatedVisibility(
                        visible = navStack.isNotEmpty(),
                        enter = YoinMotion.fadeIn(YoinMotionRole.Expressive) +
                            YoinMotion.slideInHorizontally(YoinMotionRole.Expressive) { it / 4 },
                        exit = YoinMotion.fadeOut(YoinMotionRole.Expressive) +
                            YoinMotion.slideOutHorizontally(YoinMotionRole.Expressive) { it / 3 },
                    ) {
                        // Show the real parent sub-page beneath during multi-level predictive back
                        if (navStack.size >= 2 && backProgress > 0f) {
                            val parentSub = navStack[navStack.size - 2]
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .then(beneathParallaxMod)
                                    .background(MaterialTheme.colorScheme.subPageBackgroundColor(dark)),
                            ) {
                                SubDestinationContent(
                                    destination = parentSub,
                                    onBack = {},
                                    onPush = {},
                                    onOnboardingDone = {},
                                )
                            }
                        }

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
                                .background(MaterialTheme.colorScheme.subPageBackgroundColor(dark)),
                        ) {
                            AnimatedContent(
                                targetState = displayedSub,
                                transitionSpec = {
                                    if (isPopping) {
                                        (YoinMotion.fadeIn(YoinMotionRole.Standard) +
                                            YoinMotion.slideInHorizontally(YoinMotionRole.Expressive) { -it / 5 }) togetherWith
                                            (YoinMotion.fadeOut(YoinMotionRole.Expressive) +
                                                YoinMotion.slideOutHorizontally(YoinMotionRole.Expressive) { it / 4 })
                                    } else {
                                        (YoinMotion.fadeIn(YoinMotionRole.Expressive) +
                                            YoinMotion.slideInHorizontally(YoinMotionRole.Expressive) { it / 4 }) togetherWith
                                            (YoinMotion.fadeOut(YoinMotionRole.Standard) +
                                                YoinMotion.slideOutHorizontally(YoinMotionRole.Expressive) { -it / 6 })
                                    }
                                },
                                label = "subDestinationContent",
                            ) { dest ->
                                SubDestinationContent(
                                    destination = dest,
                                    onBack = {
                                        richHaptics.pageExit()
                                        popSub()
                                    },
                                    onPush = { next ->
                                        richHaptics.pageEnter()
                                        pushSub(next)
                                    },
                                    onOnboardingDone = {
                                        richHaptics.celebrate()
                                        popSub()
                                    },
                                )
                            }
                        }
                    }

                    // Root completion toast pill (Pawify D6: checkmark + label, held 820ms)
                    SnackbarHost(
                        hostState = snackbarHostState,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(
                                bottom = when {
                                    showSideRail -> 20.dp
                                    shortWindow -> 72.dp
                                    else -> 92.dp
                                },
                                start = 16.dp,
                                end = 16.dp,
                            ),
                    ) { data ->
                        val scheme = MaterialTheme.colorScheme
                        Surface(
                            shape = CircleShape,
                            color = scheme.primaryContainer,
                            contentColor = scheme.onPrimaryContainer,
                            tonalElevation = 0.dp,
                            shadowElevation = 0.dp,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = YoinSymbols.Check,
                                    contentDescription = null,
                                    tint = scheme.onPrimaryContainer,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = data.visuals.message,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = scheme.onPrimaryContainer,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SubDestinationContent(
    destination: SubDestination,
    onBack: () -> Unit,
    onPush: (SubDestination) -> Unit,
    onOnboardingDone: () -> Unit,
) {
    when (destination) {
        SubDestination.CONTROLS -> ControlsScreen(
            onBack = onBack,
            onOpenHeadTracking = { onPush(SubDestination.HEAD_TRACKING) },
            onOpenStemTiming = { onPush(SubDestination.STEM_TIMING) },
            onOpenCallsAndMic = { onPush(SubDestination.CALLS_AND_MIC) },
        )
        SubDestination.HEAD_TRACKING -> HeadTrackingScreen(onBack = onBack)
        SubDestination.STEM_TIMING -> StemTimingScreen(onBack = onBack)
        SubDestination.CALLS_AND_MIC -> CallsAndMicScreen(onBack = onBack)
        SubDestination.ONBOARDING -> OnboardingScreen(onDone = onOnboardingDone)
        SubDestination.SETTINGS_PLAYBACK -> PlaybackSettingsScreen(onBack = onBack)
        SubDestination.SETTINGS_SYSTEM -> SystemSettingsScreen(onBack = onBack)
        SubDestination.SETTINGS_APPEARANCE -> AppearanceSettingsScreen(onBack = onBack)
        SubDestination.ADVANCED_DIAGNOSTICS -> AdvancedDiagnosticsScreen(onBack = onBack)
        SubDestination.NONE -> Unit
    }
}

/**
 * Authentic Yoin / PiliPaw shape-morphing floating navigation bar:
 * - Opaque flat surface with `seamBarSource` halftone dissolve feed.
 * - Animated horizontal label reveal (`expandHorizontally` / `shrinkHorizontally`).
 * - Genuine `MorphShape` press emblem + spring corner morph + tertiaryContainer bloom + haptic tick.
 */
@Composable
fun PodsFloatingNavBar(
    currentTab: PodsTab,
    onSelect: (PodsTab) -> Unit,
    modifier: Modifier = Modifier,
    compactBar: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    val dark = LocalPageBackdrop.current?.dark ?: podsIsDark()
    val barColor = scheme.cardContainerColor(dark)
    val haptics = LocalHapticFeedback.current
    val barHeight = if (compactBar) 58.dp else 68.dp
    val btnHeight = if (compactBar) 42.dp else 48.dp
    Surface(
        modifier = modifier
            .height(barHeight)
            .seamBarSource(MaterialTheme.shapes.extraLarge, barColor),
        shape = MaterialTheme.shapes.extraLarge,
        color = barColor,
        border = BorderStroke(1.dp, scheme.cardBorderColor(dark)),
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
                    height = btnHeight,
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        onSelect(tab)
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PodsSideRail(
    currentTab: PodsTab,
    onSelect: (PodsTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    val logoInteraction = remember { MutableInteractionSource() }
    val logoPressed by logoInteraction.collectIsPressedAsState()
    val logoMorphProgress by animateFloatAsState(
        targetValue = if (logoPressed) 1f else 0f,
        animationSpec = YoinMotion.fastSpatialSpec(role = YoinMotionRole.Expressive),
        label = "railLogoMorph",
    )
    val logoMorph = remember { Morph(MaterialShapes.Cookie7Sided, MaterialShapes.SoftBurst) }
    val logoShape = remember(logoMorph, logoMorphProgress) { MorphShape(logoMorph, logoMorphProgress.coerceIn(0f, 1f)) }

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
                .size(46.dp)
                .graphicsLayer { rotationZ = logoMorphProgress * 28f }
                .clip(logoShape)
                .background(scheme.primaryContainer)
                .clickable(interactionSource = logoInteraction, indication = null) {
                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    onSelect(PodsTab.PODS)
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = YoinSymbols.PawFilled,
                contentDescription = stringResource(R.string.app_name),
                tint = scheme.onPrimaryContainer,
                modifier = Modifier.size(23.dp),
            )
        }
        Spacer(Modifier.height(12.dp))
        val dark = LocalPageBackdrop.current?.dark ?: podsIsDark()
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = scheme.cardContainerColor(dark),
            border = BorderStroke(1.dp, scheme.cardBorderColor(dark)),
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

/**
 * Optical horizontal padding `(start, end)` for a horizontal nav pill.
 * Selected tabs compensate for `iconPlate`'s 28dp box inset around the 21dp glyph on the
 * leading edge vs the flush text edge on the trailing side while preserving total width.
 */
internal fun navButtonHorizontalPadding(selected: Boolean): Pair<Dp, Dp> =
    if (selected) 11.dp to 17.dp else 14.dp to 14.dp

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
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
    val (baseStartPad, baseEndPad) = navButtonHorizontalPadding(selected)
    val startPad by animateDpAsState(baseStartPad + extraPad / 2, YoinMotion.fastSpatialSpec(), label = "navStartPad")
    val endPad by animateDpAsState(baseEndPad + extraPad / 2, YoinMotion.fastSpatialSpec(), label = "navEndPad")
    val iconMorphProgress by animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = YoinMotion.fastSpatialSpec(role = YoinMotionRole.Expressive),
        label = "iconMorph",
    )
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
        lerp(Color.Transparent, colors.primaryContainer, sel),
        colors.tertiaryContainer,
        pressTint,
    )
    val content = lerp(
        lerp(colors.onSurfaceVariant, colors.onPrimaryContainer, sel),
        colors.onTertiaryContainer,
        pressTint,
    )
    val pressMorph = remember { Morph(MaterialShapes.Circle, MaterialShapes.Cookie7Sided) }
    val pressHaloShape = remember(pressMorph, iconMorphProgress) {
        MorphShape(pressMorph, iconMorphProgress.coerceIn(0f, 1f))
    }

    val iconPlate: @Composable () -> Unit = {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(pressHaloShape)
                .background(colors.primary.copy(alpha = iconMorphProgress * 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (selected) selectedIcon else icon,
                contentDescription = label,
                tint = content,
                modifier = Modifier.size(21.dp),
            )
        }
    }

    val baseMod = Modifier
        .clip(RoundedCornerShape(corner))
        .background(container)
        .clickable(interactionSource = interaction, indication = null, onClick = onClick)

    if (vertical) {
        Column(
            modifier = baseMod.width(height).padding(vertical = 10.dp + extraPad / 2),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            iconPlate()
            AnimatedVisibility(
                visible = selected,
                enter = fadeIn(YoinMotion.defaultEffectsSpec()) + expandVertically(YoinMotion.fastSpatialSpec()),
                exit = fadeOut(YoinMotion.fastEffectsSpec()) + shrinkVertically(YoinMotion.fastSpatialSpec()),
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall.centered(),
                    color = content,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
    } else {
        Row(
            modifier = baseMod.height(height).padding(start = startPad, end = endPad),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            iconPlate()
            AnimatedVisibility(
                visible = selected,
                enter = fadeIn(YoinMotion.defaultEffectsSpec()) + expandHorizontally(YoinMotion.fastSpatialSpec()),
                exit = fadeOut(YoinMotion.fastEffectsSpec()) + shrinkHorizontally(YoinMotion.fastSpatialSpec()),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Spacer(Modifier.width(3.dp))
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge.centered(),
                        color = content,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
