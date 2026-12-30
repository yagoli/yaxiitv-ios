package com.nuvio.app

import com.nuvio.app.features.house.GamesScreen
import com.nuvio.app.features.house.HistoryScreen
import com.nuvio.app.features.house.HouseMessage
import com.nuvio.app.features.house.LiveChannel
import com.nuvio.app.features.house.LiveScreen
import com.nuvio.app.features.house.VodKind
import com.nuvio.app.features.house.VodTabScreen
import com.nuvio.app.features.watchprogress.WatchProgressEntry
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.layout
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.nuvio.app.core.ui.DisintegrationRequest
import com.nuvio.app.features.cloud.CloudLibraryContentType
import com.nuvio.app.features.cloud.CloudLibraryFile
import com.nuvio.app.features.cloud.CloudLibraryItem
import com.nuvio.app.features.home.HomeCatalogSection
import com.nuvio.app.features.home.HomeScreen
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.library.LibraryItem
import com.nuvio.app.features.library.LibraryScreen
import com.nuvio.app.features.library.LibrarySection
import com.nuvio.app.features.library.LibrarySortOption
import com.nuvio.app.features.search.SearchScreen
import com.nuvio.app.features.settings.SettingsScreen
import com.nuvio.app.features.watchprogress.ContinueWatchingItem
import com.nuvio.app.navigation.AppRoute
import com.nuvio.app.navigation.NuvioNavigator
import kotlinx.coroutines.flow.Flow

@Composable
internal fun rememberGuardedPopBackStack(
    navController: NuvioNavigator,
    route: AppRoute,
    beforePop: () -> Unit = {},
): () -> Unit {
    var popHandled by remember(route) { mutableStateOf(false) }

    return remember(navController, route, popHandled, beforePop) {
        {
            if (!popHandled && navController.currentRoute == route) {
                popHandled = true
                beforePop()
                navController.popBackStack(expectedRoute = route)
            }
        }
    }
}

internal data class AppTabState(
    val searchListState: LazyListState,
    val homeContentGeneration: Int = 0,
    val profileId: Int? = null,
    val realSettings: Boolean = false,
    val searchFocusRequestCount: Int = 0,
    val rootActionsEnabled: Boolean = true,
    val animateHomeCollectionGifs: Boolean = true,
    val libraryDisintegrationRequest: DisintegrationRequest<String>? = null,
    val continueWatchingDisintegrationRequest: DisintegrationRequest<String>? = null,
    val requestedSettingsPageName: String? = null,
)

internal data class AppTabRequests(
    val homeScrollToTopRequests: Flow<Unit>,
    val searchScrollToTopRequests: Flow<Unit>,
    val libraryScrollToTopRequests: Flow<Unit>,
    val settingsRootActionRequests: Flow<Unit>,
)

internal data class AppTabActions(
    val onCatalogClick: ((HomeCatalogSection) -> Unit)? = null,
    val onPosterClick: ((MetaPreview) -> Unit)? = null,
    val onPosterLongClick: ((MetaPreview) -> Unit)? = null,
    val onLibraryPosterClick: ((LibraryItem) -> Unit)? = null,
    val onLibraryPosterLongClick: ((LibraryItem, LibrarySection) -> Unit)? = null,
    val onLibrarySectionViewAllClick: ((LibrarySection, LibrarySortOption) -> Unit)? = null,
    val onCloudFilePlay: ((CloudLibraryItem, CloudLibraryFile) -> Unit)? = null,
    val onConnectCloudClick: (() -> Unit)? = null,
    val onDownloadsClick: () -> Unit = {},
    val onHistoryResume: (WatchProgressEntry) -> Unit = {},
    val onHistoryOpen: (WatchProgressEntry) -> Unit = {},
    val onChannel: (LiveChannel) -> Unit = {},
    val onCalendarClick: () -> Unit = {},
    val onContinueWatchingClick: ((ContinueWatchingItem) -> Unit)? = null,
    val onContinueWatchingLongPress: ((ContinueWatchingItem) -> Unit)? = null,
    val onSwitchProfile: (() -> Unit)? = null,
    val onSettingsPageClick: ((pageName: String, title: String) -> Unit)? = null,
    val onHomescreenSettingsClick: () -> Unit = {},
    val onCatalogsSettingsClick: () -> Unit = {},
    val onMetaScreenSettingsClick: () -> Unit = {},
    val onContinueWatchingSettingsClick: () -> Unit = {},
    val onAddonsSettingsClick: () -> Unit = {},
    val onPluginsSettingsClick: () -> Unit = {},
    val onAccountSettingsClick: () -> Unit = {},
    val onSupportersContributorsSettingsClick: () -> Unit = {},
    val onLicensesAttributionsSettingsClick: () -> Unit = {},
    val onCheckForUpdatesClick: (() -> Unit)? = null,
    val onTestUpdateBannerClick: (() -> Unit)? = null,
    val onCollectionsSettingsClick: () -> Unit = {},
    val onWatchPartySettingsClick: () -> Unit = {},
    val onFolderClick: ((collectionId: String, folderId: String) -> Unit)? = null,
    val onRequestedSettingsPageConsumed: () -> Unit = {},
    val onInitialHomeContentRendered: () -> Unit = {},
)

private val AppTabActions.vodClick: (MetaPreview) -> Unit
    get() = onPosterClick ?: {}

/**
 * The screens that came with the app leave room for the status bar themselves. The tabs above
 * already do, so these slide that much under them.
 */
@Composable
private fun UnderHeader(content: @Composable () -> Unit) {
    val statusBar = WindowInsets.statusBars
    Box(
        modifier = Modifier.fillMaxSize().clipToBounds().layout { measurable, constraints ->
            val hidden = statusBar.getTop(this)
            val height = constraints.maxHeight + hidden
            val placeable = measurable.measure(constraints.copy(minHeight = height, maxHeight = height))
            layout(placeable.width, constraints.maxHeight) { placeable.place(0, -hidden) }
        },
    ) { content() }
}

@Composable
internal fun AppTabHost(
    selectedTab: AppScreenTab,
    requests: AppTabRequests,
    state: AppTabState,
    actions: AppTabActions,
    modifier: Modifier = Modifier,
) {
    // The app waits for the highlights to show itself, and it may open on another tab.
    LaunchedEffect(selectedTab) {
        if (selectedTab != AppScreenTab.Home) actions.onInitialHomeContentRendered()
    }
    RootTabHost(
        selectedTab = selectedTab,
        modifier = modifier,
        active = state.rootActionsEnabled,
        profileId = state.profileId,
    ) { tab ->
        when (tab) {
            AppScreenTab.Live -> LiveScreen()
            AppScreenTab.Movies -> VodTabScreen(VodKind.MOVIES, actions.vodClick, actions.onPosterLongClick)
            AppScreenTab.Series -> VodTabScreen(VodKind.SERIES, actions.vodClick, actions.onPosterLongClick)
            AppScreenTab.Anime -> VodTabScreen(VodKind.ANIME, actions.vodClick, actions.onPosterLongClick)
            AppScreenTab.Kids -> VodTabScreen(VodKind.KIDS, actions.vodClick, actions.onPosterLongClick)
            AppScreenTab.Games -> GamesScreen(onChannel = actions.onChannel)
            AppScreenTab.History -> HistoryScreen(
                onResume = actions.onHistoryResume,
                onOpen = actions.onHistoryOpen,
                onChannel = actions.onChannel,
            )

            AppScreenTab.Home -> UnderHeader {
                key(state.homeContentGeneration) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        HomeScreen(
                            modifier = Modifier.fillMaxSize(),
                            animateCollectionGifs = state.animateHomeCollectionGifs,
                            scrollToTopRequests = requests.homeScrollToTopRequests,
                            onCatalogClick = actions.onCatalogClick,
                            onPosterClick = actions.onPosterClick,
                            onPosterLongClick = actions.onPosterLongClick,
                            onContinueWatchingClick = actions.onContinueWatchingClick,
                            onContinueWatchingLongPress = actions.onContinueWatchingLongPress,
                            continueWatchingDisintegrationRequest = state.continueWatchingDisintegrationRequest,
                            onFolderClick = actions.onFolderClick,
                            onInitialContentRendered = actions.onInitialHomeContentRendered,
                        )
                    }
                }
            }

            AppScreenTab.Search -> UnderHeader {
                SearchScreen(
                    modifier = Modifier.fillMaxSize(),
                    listState = state.searchListState,
                    onPosterClick = actions.onPosterClick,
                    onPosterLongClick = actions.onPosterLongClick,
                    searchFocusRequestCount = state.searchFocusRequestCount,
                    scrollToTopRequests = requests.searchScrollToTopRequests,
                )
            }

            AppScreenTab.Library -> UnderHeader {
                LibraryScreen(
                    modifier = Modifier.fillMaxSize(),
                    scrollToTopRequests = requests.libraryScrollToTopRequests,
                    onPosterClick = actions.onLibraryPosterClick,
                    onPosterLongClick = actions.onLibraryPosterLongClick,
                    onSectionViewAllClick = actions.onLibrarySectionViewAllClick,
                    onCloudFilePlay = actions.onCloudFilePlay,
                    onConnectCloudClick = actions.onConnectCloudClick,
                    onCatalogClick = actions.onCatalogClick,
                    onPreviewClick = actions.onPosterClick,
                    onPreviewLongClick = actions.onPosterLongClick,
                    onDownloadsClick = actions.onDownloadsClick,
                    onCalendarClick = actions.onCalendarClick,
                    disintegrationRequest = state.libraryDisintegrationRequest,
                )
            }

            AppScreenTab.Settings -> if (!state.realSettings) {
                HouseMessage("Em ajuste")
            } else UnderHeader {
                SettingsScreen(
                    modifier = Modifier.fillMaxSize(),
                    rootActionRequests = requests.settingsRootActionRequests,
                    requestedPageName = state.requestedSettingsPageName,
                    onRequestedPageConsumed = actions.onRequestedSettingsPageConsumed,
                    rootActionsEnabled = state.rootActionsEnabled,
                    isSelectedTab = selectedTab == AppScreenTab.Settings,
                    onNavigatePage = actions.onSettingsPageClick,
                    onSwitchProfile = actions.onSwitchProfile,
                    onHomescreenClick = actions.onHomescreenSettingsClick,
                    onCatalogsClick = actions.onCatalogsSettingsClick,
                    onMetaScreenClick = actions.onMetaScreenSettingsClick,
                    onContinueWatchingClick = actions.onContinueWatchingSettingsClick,
                    onAddonsClick = actions.onAddonsSettingsClick,
                    onPluginsClick = actions.onPluginsSettingsClick,
                    onAccountClick = actions.onAccountSettingsClick,
                    onSupportersContributorsClick = actions.onSupportersContributorsSettingsClick,
                    onLicensesAttributionsClick = actions.onLicensesAttributionsSettingsClick,
                    onCheckForUpdatesClick = actions.onCheckForUpdatesClick,
                    onTestUpdateBannerClick = actions.onTestUpdateBannerClick,
                    onCollectionsClick = actions.onCollectionsSettingsClick,
                    onWatchPartyClick = actions.onWatchPartySettingsClick,
                )
            }
        }
    }
}

internal fun ContinueWatchingItem.isCloudLibraryContinueWatchingItem(): Boolean =
    parentMetaType.equals(CloudLibraryContentType, ignoreCase = true)
