package com.nuvio.app

import androidx.compose.runtime.Composable
import com.nuvio.app.features.house.HistoryScreen
import com.nuvio.app.features.watchprogress.ContinueWatchingItem
import com.nuvio.app.features.watchprogress.toContinueWatchingItem
import com.nuvio.app.navigation.DetailRoute
import com.nuvio.app.navigation.HistoryRoute
import com.nuvio.app.navigation.NuvioNavigator

@Composable
internal fun HistoryDestination(
    route: HistoryRoute,
    navController: NuvioNavigator,
    onResume: (ContinueWatchingItem) -> Unit,
) {
    val onBack = rememberGuardedPopBackStack(navController, route)
    HistoryScreen(
        onBack = onBack,
        onResume = { entry -> onResume(entry.toContinueWatchingItem()) },
        onOpen = { entry ->
            navController.navigate(
                DetailRoute(type = entry.parentMetaType, id = entry.parentMetaId, title = entry.title),
            )
        },
    )
}
