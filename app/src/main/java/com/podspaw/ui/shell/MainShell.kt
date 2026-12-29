package com.podspaw.ui.shell

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.graphics.shapes.Morph
import com.gpo.yoin.symbols.YoinSymbols
import com.podspaw.R
import com.podspaw.audio.engine.AutoEqUiState
import com.podspaw.core.settings.AppSettings
import com.podspaw.data.PodsRepository
import com.podspaw.data.PodsUiState
import com.podspaw.data.dashboardMode
import com.podspaw.protocol.ListeningMode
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

internal fun PodsTab.isAvailable(eqAvailable: Boolean): Boolean = this != PodsTab.EQ || eqAvailable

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

/** Drop device-only pages, including restored children, when the buds return to the case. */
internal fun availableSubDestinations(
    stack: List<SubDestination>,
    controlsAvailable: Boolean,
): List<SubDestination> {
    if (controlsAvailable) return stack
    return stack.takeWhile {
        when (it) {
            SubDestination.CONTROLS, SubDestination.HEAD_TRACKING,
            SubDestination.STEM_TIMING, SubDestination.CALLS_AND_MIC -> false
            else -> true
        }
    }
}

private val SubDestinationStackSaver = listSaver<List<SubDestination>, String>(
    save = { list -> list.map { it.name } },
    restore = { names ->
        names.mapNotNull { name ->
            runCatching { SubDestination.valueOf(name) }.getOrNull()
                ?.takeIf { it != SubDestination.NONE }
        }
    },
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
    val eqAvailable = rememberPodsSlice(PodsUiState::mediaAvailable)
    var currentTab by rememberSaveable { mutableStateOf(initialTab) }
    LaunchedEffect(currentTab, eqAvailable) {
        if (!currentTab.isAvailable(eqAvailable)) currentTab = PodsTab.PODS
    }
    var navStack by rememberSaveable(stateSaver = SubDestinationStackSaver) {
        mutableStateOf(seedStack)
    }
    val controlsAvailable = rememberPodsSlice(PodsUiState::isConnected)
    // A shortcut is an entry action, not part of the saved navigation stack.
    var focusOneBud by remember { mutableStateOf(false) }
    LaunchedEffect(controlsAvailable, navStack) {
        if (!controlsAvailable || navStack.lastOrNull() != SubDestination.CONTROLS) focusOneBud = false
        if (!controlsAvailable) navStack = availableSubDestinations(navStack, false)
    }
    val subTransition = rememberSubNavTransitionState()
    val richHaptics = rememberRichHaptics()
    val topSub = navStack.lastOrNull() ?: SubDestination.NONE

    val pushSub: (SubDestination) -> Unit = { dest ->
        val next = pushSubDestination(navStack, dest)
        if (next != navStack) {
            subTransition.beginPush(waitForControlsLayout = dest == SubDestination.CONTROLS)
            navStack = next
        }
    }
    val openControls: (Boolean) -> Unit = { fromOneBudHint ->
        focusOneBud = fromOneBudHint
        richHaptics.pageEnter()
        pushSub(SubDestination.CONTROLS)
    }
    val popSubWithTransition: (Boolean) -> Unit = { playHaptic ->
        val currentTop = navStack.lastOrNull()
        if (currentTop != null) {
            subTransition.triggerButtonBack(currentTop) {
                navStack = popSubDestination(navStack)
                if (playHaptic) richHaptics.pageExit()
            }
        }
    }

    val showSideRail = useSideRail()
    val shortWindow = isShortWindow()
    val railRight by SideRailRight.state.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val toastScope = rememberCoroutineScope()
    val onboardingCompleted by AppSettings.onboardingCompleted.state.collectAsState()
    val ancAuraTint by AppSettings.ancAuraTint.state.collectAsState()
    val modeAuraState = rememberPodsSlice { if (it.isConnected) it.dashboardMode else null }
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
        modeAuraState,
        ancAuraTint,
        scheme.outline,
        scheme.outlineVariant,
        scheme.surfaceContainerLow,
    ) {
        modeTintedBackdrop(
            baseBackdrop = baseBackdrop,
            listeningMode = modeAuraState ?: ListeningMode.OFF,
            connected = modeAuraState != null,
            ancAuraTint = ancAuraTint,
            scheme = scheme,
        )
    }

    // Single-owner opaque-card predictive back handler for pushed sub-destinations.
    val canDismissSub = navStack.isNotEmpty() &&
        (topSub != SubDestination.ONBOARDING || onboardingCompleted)

    PredictiveBackHandler(enabled = canDismissSub) { progressFlow ->
        val targetToPop = navStack.lastOrNull()
        var receivedEvent = false
        try {
            progressFlow.collect { event ->
                receivedEvent = true
                subTransition.onGestureProgress(event.progress, event.swipeEdge)
            }
            if (targetToPop != null && navStack.lastOrNull() == targetToPop) {
                if (receivedEvent) {
                    subTransition.commitGestureBack(targetToPop) {
                        navStack = popSubDestination(navStack)
                        richHaptics.pageExit()
                    }
                } else {
                    subTransition.triggerButtonBack(targetToPop) {
                        navStack = popSubDestination(navStack)
                        richHaptics.pageExit()
                    }
                }
            }
        } catch (_: CancellationException) {
            if (receivedEvent) {
                subTransition.cancelGestureBack()
            }
        }
    }

    val exitingDest = subTransition.exitingDestination
    val renderStack = remember(navStack, exitingDest, controlsAvailable) {
        val visible = if (exitingDest != null && navStack.lastOrNull() != exitingDest) {
            navStack + exitingDest
        } else {
            navStack
        }
        // Gate rendering immediately, including the outgoing page of an in-flight back gesture.
        availableSubDestinations(visible, controlsAvailable)
    }
    val mainTabIsBeneath = renderStack.size == 1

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
                                            onOpenControls = { openControls(false) },
                                            onOpenOneBudSettings = { openControls(true) },
                                            stageVisible = dashboardStageVisible(renderStack.size, subTransition.phase),
                                        )
                                        // Drop editors and sheets immediately, including during the exit animation.
                                        PodsTab.EQ -> if (eqAvailable) AutoEqScreen()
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

                    // Main tabs keep full alpha=1f and a permanently mounted graphicsLayer to prevent
                    // ghost bleed-through and layer teardown flickers during predictive back.
                    val mainTabParallaxMod = Modifier.graphicsLayer {
                        translationX = if (mainTabIsBeneath && subTransition.phase != SubNavPhase.IDLE) {
                            subTransition.beneathPose(dark, density).translationX
                        } else {
                            0f
                        }
                    }

                    if (showSideRail) {
                        Row(modifier = Modifier.fillMaxSize().then(mainTabParallaxMod)) {
                            if (!railRight) {
                                PodsSideRail(currentTab = currentTab, eqAvailable = eqAvailable, onSelect = { currentTab = it })
                            }
                            contentBlock(Modifier.weight(1f).fillMaxHeight())
                            if (railRight) {
                                PodsSideRail(currentTab = currentTab, eqAvailable = eqAvailable, onSelect = { currentTab = it })
                            }
                        }
                    } else {
                        Box(modifier = Modifier.fillMaxSize()) {
                            contentBlock(Modifier.fillMaxSize().then(mainTabParallaxMod))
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
                                eqAvailable = eqAvailable,
                                compactBar = shortWindow,
                                onSelect = { currentTab = it },
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .then(mainTabParallaxMod)
                                    .navigationBarsPadding()
                                    .padding(
                                        horizontal = 24.dp,
                                        vertical = if (shortWindow) 8.dp else 12.dp,
                                    ),
                            )
                        }
                    }

                    val subBg = MaterialTheme.colorScheme.subPageBackgroundColor(dark)
                    val borderColor = MaterialTheme.colorScheme.outlineVariant

                    // Opaque gap filler beneath parent sub-pages during Depth 2 parallax.
                    if (renderStack.size >= 2) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .zIndex(0.25f)
                                .background(subBg),
                        )
                    }

                    // Dedicated full-screen scrim separating the active beneath layer from the
                    // opaque foreground sub-page card. Never shifts horizontally with parallax.
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .zIndex(1f)
                            .drawBehind {
                                if (renderStack.isNotEmpty() && subTransition.phase != SubNavPhase.IDLE) {
                                    val alpha = subTransition.beneathPose(dark, density).scrimAlpha
                                    if (alpha > 0.001f) {
                                        drawRect(Color.Black.copy(alpha = alpha))
                                    }
                                }
                            },
                    )

                    // Keyed, opaque sub-destination layers so Depth 2->1 keeps parent state and
                    // scroll position alive and hands off gesture->commit with exact C0 continuity.
                    renderStack.forEachIndexed { index, dest ->
                        key(dest) {
                            val isTopLayer = index == renderStack.lastIndex
                            val isDirectBeneathSub = index == renderStack.lastIndex - 1
                            val isExitingLayer = dest == exitingDest
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .zIndex(if (isTopLayer) 2f else 0.5f)
                                    .graphicsLayer {
                                        if (isTopLayer) {
                                            val pose = subTransition.foregroundPose(size.width, density)
                                            scaleX = pose.scale
                                            scaleY = pose.scale
                                            translationX = pose.translationX
                                            shadowElevation = pose.shadowElevationDp * density
                                            clip = pose.clip
                                            shape = if (pose.clip) {
                                                RoundedCornerShape(pose.cornerRadiusDp.dp)
                                            } else {
                                                RectangleShape
                                            }
                                        } else {
                                            scaleX = 1f
                                            scaleY = 1f
                                            translationX = if (isDirectBeneathSub && subTransition.phase != SubNavPhase.IDLE) {
                                                subTransition.beneathPose(dark, density).translationX
                                            } else {
                                                0f
                                            }
                                            shadowElevation = 0f
                                            clip = false
                                            shape = RectangleShape
                                        }
                                    }
                                    .background(subBg)
                                    .drawWithContent {
                                        drawContent()
                                        if (isTopLayer) {
                                            val pose = subTransition.foregroundPose(size.width, density)
                                            if (pose.borderAlpha > 0.01f && pose.cornerRadiusDp > 0.5f) {
                                                val strokePx = 1.dp.toPx()
                                                val half = strokePx / 2f
                                                val r = (pose.cornerRadiusDp * density - half).coerceAtLeast(0f)
                                                drawRoundRect(
                                                    color = borderColor.copy(alpha = pose.borderAlpha),
                                                    topLeft = Offset(half, half),
                                                    size = Size(size.width - strokePx, size.height - strokePx),
                                                    cornerRadius = CornerRadius(r, r),
                                                    style = Stroke(width = strokePx),
                                                )
                                            }
                                        }
                                    }
                                    .pointerInput(isTopLayer, isExitingLayer) {
                                        val pass = if (isExitingLayer || !isTopLayer) {
                                            PointerEventPass.Initial
                                        } else {
                                            PointerEventPass.Main
                                        }
                                        awaitPointerEventScope {
                                            while (true) {
                                                val event = awaitPointerEvent(pass = pass)
                                                event.changes.forEach { it.consume() }
                                            }
                                        }
                                    },
                            ) {
                                SubDestinationContent(
                                    destination = dest,
                                    focusOneBud = focusOneBud && isTopLayer && !isExitingLayer,
                                    pageSettled = isTopLayer && subTransition.phase == SubNavPhase.IDLE,
                                    onBack = {
                                        if (!isExitingLayer) {
                                            popSubWithTransition(true)
                                        }
                                    },
                                    onPush = { next ->
                                        if (!isExitingLayer) {
                                            richHaptics.pageEnter()
                                            pushSub(next)
                                        }
                                    },
                                    onOnboardingDone = {
                                        if (!isExitingLayer) {
                                            richHaptics.celebrate()
                                            popSubWithTransition(false)
                                        }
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
                            .zIndex(3f)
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
    focusOneBud: Boolean,
    pageSettled: Boolean,
    onBack: () -> Unit,
    onPush: (SubDestination) -> Unit,
    onOnboardingDone: () -> Unit,
) {
    when (destination) {
        SubDestination.CONTROLS -> ControlsScreen(
            onBack = onBack,
            focusOneBud = focusOneBud,
            pageSettled = pageSettled,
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
    eqAvailable: Boolean,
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
                    enabled = tab.isAvailable(eqAvailable),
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
    eqAvailable: Boolean,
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
                        enabled = tab.isAvailable(eqAvailable),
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
    enabled: Boolean,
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
        .alpha(if (enabled) 1f else 0.38f)
        .clickable(enabled = enabled, interactionSource = interaction, indication = null, onClick = onClick)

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
