package com.nuvio.app.features.house

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.History
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.app.AppScreenTab
import com.nuvio.app.features.library.LibraryDownloadsButton
import com.nuvio.app.features.watched.WatchedClock
import kotlinx.coroutines.delay
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.app_brand_name
import nuvio.composeapp.generated.resources.app_logo_wordmark
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/** Same tabs, in the same order, as on the TV. History and downloads have their own buttons above them. */
internal val HouseTabs: List<Pair<AppScreenTab, String>> = listOf(
    AppScreenTab.Live to "TV",
    AppScreenTab.Home to "Destaques",
    AppScreenTab.Movies to "Filmes",
    AppScreenTab.Series to "Séries",
    AppScreenTab.Anime to "Anime",
    AppScreenTab.Kids to "Kids",
    AppScreenTab.Games to "Jogos",
    AppScreenTab.Search to "Buscar",
    AppScreenTab.Library to "Minha lista",
    AppScreenTab.Settings to "Ajustes",
)

@Composable
internal fun HouseHeader(
    selected: AppScreenTab,
    onSelect: (AppScreenTab) -> Unit,
    onDownloads: () -> Unit,
    onRealSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tabsState = rememberLazyListState()
    LaunchedEffect(selected) {
        val index = HouseTabs.indexOfFirst { it.first == selected }
        if (index >= 0) tabsState.animateScrollToItem((index - 1).coerceAtLeast(0))
    }
    Column(modifier = modifier.fillMaxWidth().houseBackground().statusBarsPadding()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Image(
                painter = painterResource(Res.drawable.app_logo_wordmark),
                contentDescription = stringResource(Res.string.app_brand_name),
                modifier = Modifier.height(32.dp),
            )
            Spacer(Modifier.weight(1f))
            LibraryDownloadsButton(onClick = onDownloads)
            HouseButton(
                onClick = { onSelect(AppScreenTab.History) },
                selected = selected == AppScreenTab.History,
                corner = 20.dp,
            ) {
                Icon(
                    imageVector = Icons.Rounded.History,
                    contentDescription = "Histórico",
                    tint = HouseColors.yellow,
                    modifier = Modifier.padding(9.dp).size(24.dp),
                )
            }
            HouseClock(Modifier.padding(horizontal = 8.dp))
        }
        LazyRow(
            state = tabsState,
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items(HouseTabs, key = { it.first.name }) { (tab, label) ->
                val active = tab == selected
                HouseButton(
                    onClick = { onSelect(tab) },
                    onLongClick = if (tab == AppScreenTab.Settings) onRealSettings else null,
                    selected = active,
                    corner = 20.dp,
                ) {
                    Text(
                        text = label,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        color = if (active) HouseColors.text else HouseColors.muted,
                        fontSize = 16.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
internal fun HouseClock(modifier: Modifier = Modifier) {
    val time by produceState(HouseTime.hour(WatchedClock.nowEpochMs())) {
        while (true) {
            value = HouseTime.hour(WatchedClock.nowEpochMs())
            delay(10_000L)
        }
    }
    Text(text = time, modifier = modifier.width(50.dp), color = HouseColors.text, fontSize = 17.sp, maxLines = 1)
}
