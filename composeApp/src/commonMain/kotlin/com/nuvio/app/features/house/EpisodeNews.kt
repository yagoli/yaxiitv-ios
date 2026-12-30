package com.nuvio.app.features.house

import androidx.compose.runtime.Immutable
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.watched.WatchedClock
import com.nuvio.app.features.watchprogress.WatchProgressEntry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit

@Immutable
data class EpisodeTag(val text: String, val isNew: Boolean)

/** An episode with a known day, in the order of the show. */
data class DatedEpisode(val season: Int, val episode: Int, val day: Long)

/** Tells what came out, or is about to, after the last episode the person watched. */
internal object EpisodeNews {
    fun tag(
        episodes: List<DatedEpisode>,
        season: Int,
        episode: Int,
        lastWatched: Long,
        today: Long
    ): EpisodeTag? {
        val ahead = episodes
            .filter { it.season > season || (it.season == season && it.episode > episode) }
            .distinctBy { it.season to it.episode }
        // Older ones not watched yet are not news.
        val fresh = ahead.count { it.day in lastWatched..today }
        if (fresh > 0) return EpisodeTag(if (fresh == 1) "Novo ep" else "$fresh novos eps", isNew = true)
        val next = ahead.map { it.day }.filter { it > today }.minOrNull() ?: return null
        val days = next - today
        return EpisodeTag(if (days == 1L) "Próximo ep amanhã" else "Próximo ep em $days dias", isNew = false)
    }
}

internal object EpisodeNewsRepository {
    private class Read(val at: Long, val episodes: List<DatedEpisode>)

    private const val MAX_AGE_MS = 3L * 60 * 60 * 1000
    private val cache = HashMap<String, Read>()
    private val lock = Mutex()
    private val gate = Semaphore(3)

    suspend fun tagFor(entry: WatchProgressEntry): EpisodeTag? {
        val episode = entry.episodeNumber ?: return null
        return EpisodeNews.tag(
            episodes = gate.withPermit { episodesOf(entry) },
            season = entry.seasonNumber ?: 1,
            episode = episode,
            lastWatched = HouseTime.localDay(entry.lastUpdatedEpochMs),
            today = HouseTime.localDay(WatchedClock.nowEpochMs()),
        )
    }

    private suspend fun episodesOf(entry: WatchProgressEntry): List<DatedEpisode> {
        val now = WatchedClock.nowEpochMs()
        val known = lock.withLock { cache[entry.parentMetaId] }
        if (known != null && now - known.at < MAX_AGE_MS) return known.episodes
        val meta = try {
            MetaDetailsRepository.fetch(entry.parentMetaType, entry.parentMetaId, cacheResult = false)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Throwable) {
            null
        } ?: return known?.episodes.orEmpty()
        val episodes = meta.videos.mapNotNull { video ->
            // Season zero holds specials.
            val season = video.season?.takeIf { it > 0 } ?: return@mapNotNull null
            val number = video.episode ?: return@mapNotNull null
            HouseTime.parseDay(video.released)?.let { DatedEpisode(season, number, it) }
        }
        lock.withLock { cache[entry.parentMetaId] = Read(now, episodes) }
        return episodes
    }
}
