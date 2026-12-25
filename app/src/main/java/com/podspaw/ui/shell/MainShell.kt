package com.podspaw.ui.shell

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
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
import com.podspaw.ui.components.SideRailRight
import com.podspaw.ui.components.SideRailWidthDp
import com.podspaw.ui.components.useSideRail
import com.podspaw.ui.theme.ContinuousRoundedCornerShape
import com.podspaw.ui.theme.YoinMotion
import com.podspaw.ui.theme.YoinMotionRole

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

    ExpressivePageBackground(modifier = Modifier.fillMaxSize()) {
        if (subDestination != SubDestination.NONE) {
            AnimatedContent(
                targetState = subDestination,
                transitionSpec = {
                    (YoinMotion.fadeIn(YoinMotionRole.Expressive) +
                        YoinMotion.slideInHorizontally(YoinMotionRole.Expressive) { it / 5 }) togetherWith
                        (YoinMotion.fadeOut(YoinMotionRole.Expressive) +
                            YoinMotion.slideOutHorizontally(YoinMotionRole.Expressive) { -it / 8 })
                },
                label = "subDest",
            ) { dest ->
                when (dest) {
                    SubDestination.CONTROLS -> ControlsScreen(onBack = { subDestination = SubDestination.NONE })
                    SubDestination.HEARING -> HearingScreen(onBack = { subDestination = SubDestination.NONE })
                    SubDestination.ONBOARDING -> OnboardingScreen(onDone = { subDestination = SubDestination.NONE })
                    SubDestination.NONE -> Unit
                }
            }
            return@ExpressivePageBackground
        }

        val contentBlock: @Composable (Modifier) -> Unit = { mod ->
            val bottomInset = if (showSideRail) 0.dp else 92.dp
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

        if (showSideRail) {
            Row(modifier = Modifier.fillMaxSize()) {
                if (!railRight) {
                    PodsSideRail(
                        currentTab = currentTab,
                        onSelect = { currentTab = it },
                    )
                }
                contentBlock(Modifier.weight(1f).fillMaxHeight())
                if (railRight) {
                    PodsSideRail(
                        currentTab = currentTab,
                        onSelect = { currentTab = it },
                    )
                }
            }
        } else {
            Box(modifier = Modifier.fillMaxSize()) {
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
    }
}

@Composable
fun PodsFloatingNavBar(
    currentTab: PodsTab,
    onSelect: (PodsTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.height(64.dp),
        shape = CircleShape,
        color = scheme.surfaceContainerHigh,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            PodsTab.entries.forEach { tab ->
                val selected = tab == currentTab
                val bgColor by animateColorAsState(
                    targetValue = if (selected) scheme.primaryContainer else scheme.surfaceContainerHigh,
                    animationSpec = YoinMotion.fastEffectsSpec(),
                    label = "navBg",
                )
                val fgColor by animateColorAsState(
                    targetValue = if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                    animationSpec = YoinMotion.fastEffectsSpec(),
                    label = "navFg",
                )
                Row(
                    modifier = Modifier
                        .height(48.dp)
                        .clip(CircleShape)
                        .background(bgColor)
                        .clickable { onSelect(tab) }
                        .padding(horizontal = if (selected) 20.dp else 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = if (selected) tab.selectedIcon else tab.icon,
                        contentDescription = stringResource(tab.labelRes),
                        tint = fgColor,
                        modifier = Modifier.size(22.dp),
                    )
                    if (selected) {
                        Text(
                            text = stringResource(tab.labelRes),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = fgColor,
                            maxLines = 1,
                        )
                    }
                }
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
        // Brand paw emblem at top of rail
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
        Spacer(Modifier.height(16.dp))
        PodsTab.entries.forEach { tab ->
            val selected = tab == currentTab
            val bgColor by animateColorAsState(
                targetValue = if (selected) scheme.primaryContainer else scheme.surfaceContainerLow,
                animationSpec = YoinMotion.fastEffectsSpec(),
                label = "railBg",
            )
            val fgColor by animateColorAsState(
                targetValue = if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                animationSpec = YoinMotion.fastEffectsSpec(),
                label = "railFg",
            )
            Column(
                modifier = Modifier
                    .clip(ContinuousRoundedCornerShape(18.dp))
                    .background(bgColor)
                    .clickable { onSelect(tab) }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = if (selected) tab.selectedIcon else tab.icon,
                    contentDescription = stringResource(tab.labelRes),
                    tint = fgColor,
                    modifier = Modifier.size(22.dp),
                )
                Text(
                    text = stringResource(tab.labelRes),
                    style = MaterialTheme.typography.labelSmall,
                    color = fgColor,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                )
            }
        }
    }
}
