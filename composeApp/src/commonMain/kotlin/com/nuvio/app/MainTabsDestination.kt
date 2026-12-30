package com.nuvio.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.LocalNuvioBottomNavigationOverlayPadding
import com.nuvio.app.core.ui.PlatformBackHandler
import com.nuvio.app.features.house.HouseChrome
import com.nuvio.app.features.house.HouseHeader
import com.nuvio.app.features.house.houseBackground
import com.nuvio.app.features.profiles.NuvioProfile

/** The tabs on top, like on the TV, with the open one below them. */
@Suppress("UNUSED_PARAMETER")
@Composable
internal fun MainTabsDestination(
    selectedTab: AppScreenTab,
    initialHomeReady: Boolean,
    rootRouteActive: Boolean,
    useTabletFloatingTabBar: Boolean,
    useNativeNavigation: Boolean,
    useNativeTabBar: Boolean,
    liquidGlassNativeTabBarSupported: Boolean,
    liquidGlassNativeTabBarEnabled: Boolean,
    requests: AppTabRequests,
    state: AppTabState,
    actions: (isTabletLayout: Boolean) -> AppTabActions,
    onBack: () -> Unit,
    onTabSelected: (AppScreenTab) -> Unit,
    onProfileSelected: (NuvioProfile) -> Unit,
    onAddProfileRequested: () -> Unit,
) {
    val fullscreen = HouseChrome.fullscreen && selectedTab == AppScreenTab.Live
    PlatformBackHandler(enabled = rootRouteActive && !fullscreen, onBack = onBack)
    val tabActions = remember(actions) { actions(false) }
    // The real settings only open by holding the tab.
    var realSettings by rememberSaveable { mutableStateOf(false) }
    val askedForSettings = state.requestedSettingsPageName != null

    Column(modifier = Modifier.fillMaxSize().houseBackground().alpha(if (initialHomeReady) 1f else 0f)) {
        if (!fullscreen) {
            HouseHeader(
                selected = selectedTab,
                onSelect = { tab ->
                    if (tab == AppScreenTab.Settings) realSettings = false
                    onTabSelected(tab)
                },
                onDownloads = tabActions.onDownloadsClick,
                onRealSettings = {
                    realSettings = true
                    if (selectedTab != AppScreenTab.Settings) onTabSelected(AppScreenTab.Settings)
                },
            )
        }
        Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
            CompositionLocalProvider(LocalNuvioBottomNavigationOverlayPadding provides 0.dp) {
                AppTabHost(
                    selectedTab = selectedTab,
                    requests = requests,
                    state = state.copy(realSettings = realSettings || askedForSettings),
                    actions = tabActions,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}
