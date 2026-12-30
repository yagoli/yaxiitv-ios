package com.nuvio.app.features.house

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import com.nuvio.app.features.addons.httpGetText
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.watched.WatchedClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/** True only for movies in Brazilian theaters right now. */
@Composable
internal fun isInTheaters(item: MetaPreview): Boolean {
    if (!item.type.equals("movie", ignoreCase = true)) return false
    val showing by produceState(false, item.id, item.name) { value = NowPlaying.isShowing(item) }
    return showing
}

/** What the theaters of São Paulo are showing, which covers the national releases. */
internal object NowPlaying {
    private const val URL = "https://api-content.ingresso.com/v0/events/city/1/partnership/home"
    private const val MAX_AGE_MS = 6L * 60 * 60 * 1000
    private const val RETRY_MS = 5L * 60 * 1000
    private const val MAX_DAYS = 120L
    private val YEAR = Regex("(19|20)\\d{2}")

    private val mutex = Mutex()
    private var years: Map<String, Int> = emptyMap()
    private var readAt = 0L

    suspend fun isShowing(item: MetaPreview): Boolean {
        val year = load()[ChannelNames.plain(item.name)] ?: return false
        // Old movies can share the title of a new one.
        val itemYear = YEAR.find(item.releaseInfo ?: item.rawReleaseDate ?: return true)?.value?.toIntOrNull()
            ?: return true
        return itemYear in (year - 1)..(year + 1)
    }

    /** Title, in Portuguese and in the original language, to the year of release. */
    private suspend fun load(): Map<String, Int> = mutex.withLock {
        val now = WatchedClock.nowEpochMs()
        if (now - readAt < (if (years.isEmpty()) RETRY_MS else MAX_AGE_MS)) return@withLock years
        try {
            val fresh = withContext(Dispatchers.Default) { parse(httpGetText(URL), HouseTime.localDay(now)) }
            if (fresh.isNotEmpty()) years = fresh
        } catch (error: CancellationException) {
            throw error
        } catch (_: Throwable) {
            // Tried again later.
        }
        readAt = now
        years
    }

    internal fun parse(text: String, today: Long): Map<String, Int> {
        val result = HashMap<String, Int>()
        val movies = houseJson.parseToJsonElement(text) as? JsonArray ?: return result
        movies.filterIsInstance<JsonObject>().forEach { movie ->
            if (listOf("inPreSale", "isReexhibition", "isComingSoon").any { movie.text(it) == "true" }) return@forEach
            val premiere = HouseTime.parseDay(movie.child("premiereDate")?.text("localDate")?.take(10)) ?: return@forEach
            // Anniversary sessions and classics are not releases.
            if (premiere > today || premiere < today - MAX_DAYS) return@forEach
            listOfNotNull(movie.text("title"), movie.text("originalTitle"))
                .map(ChannelNames::plain)
                .filter { it.isNotEmpty() }
                .forEach { result[it] = HouseTime.dateOf(premiere).first }
        }
        return result
    }
}
