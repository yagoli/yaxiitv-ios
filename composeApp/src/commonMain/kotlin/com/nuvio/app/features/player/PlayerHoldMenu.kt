package com.nuvio.app.features.player

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioBottomSheetActionRow
import com.nuvio.app.core.ui.NuvioModalBottomSheet
import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.core.ui.nuvioSafeBottomPadding
import com.nuvio.app.features.downloads.DownloadsRepository
import com.nuvio.app.features.streams.StreamBehaviorHints
import com.nuvio.app.features.streams.StreamItem
import com.nuvio.app.features.streams.StreamProxyHeaders

/** Opens by holding a finger on the video. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlayerScreenRuntime.PlayerHoldMenu() {
    if (!showHoldMenu) return
    NuvioModalBottomSheet(
        onDismissRequest = { showHoldMenu = false },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(bottom = nuvioSafeBottomPadding(16.dp))) {
            NuvioBottomSheetActionRow(
                title = if (isSeries) "Baixar este episódio" else "Baixar",
                icon = Icons.Rounded.Download,
                onClick = {
                    showHoldMenu = false
                    downloadCurrentVideo()
                },
            )
            NuvioBottomSheetActionRow(
                title = "Mudar velocidade",
                icon = Icons.Rounded.Speed,
                onClick = {
                    showHoldMenu = false
                    cyclePlaybackSpeed()
                },
            )
        }
    }
}

private fun PlayerScreenRuntime.downloadCurrentVideo() {
    val videoId = activeVideoId ?: parentMetaId
    val playing = activeSourceUrl.trim()
    val existing = DownloadsRepository.findPlayableDownloadByVideoId(videoId)
    if (existing != null || playing.startsWith("file:")) {
        NuvioToastController.show("Já está nos baixados")
        return
    }
    val result = DownloadsRepository.enqueueFromStream(
        contentType = contentType ?: parentMetaType,
        videoId = videoId,
        parentMetaId = parentMetaId,
        parentMetaType = parentMetaType,
        title = title,
        logo = logo,
        poster = poster,
        background = background,
        seasonNumber = activeSeasonNumber,
        episodeNumber = activeEpisodeNumber,
        episodeTitle = activeEpisodeTitle,
        episodeThumbnail = activeEpisodeThumbnail,
        stream = streamBeingPlayed(playing),
    )
    NuvioToastController.show(result.toastMessage())
}

/** The very link that is playing, so the download is of the source the person chose. */
private fun PlayerScreenRuntime.streamBeingPlayed(playing: String): StreamItem {
    val current = activeStream
    val torrent = activeTorrentInfoHash != null
    val local = "://127.0.0.1" in playing || "://localhost" in playing
    if (current != null && (torrent || local || !playing.startsWith("http"))) return current
    val hints = current?.behaviorHints ?: StreamBehaviorHints()
    val base = current ?: StreamItem(
        name = activeStreamTitle,
        addonName = activeProviderName,
        addonId = activeProviderAddonId.orEmpty(),
        infoHash = activeTorrentInfoHash,
        fileIdx = activeTorrentFileIdx,
    )
    if (torrent) return base
    return base.copy(
        url = playing,
        behaviorHints = hints.copy(
            filename = hints.filename ?: activeSourceFilename,
            proxyHeaders = StreamProxyHeaders(
                request = activeSourceHeaders,
                response = activeSourceResponseHeaders,
            ),
        ),
    )
}
