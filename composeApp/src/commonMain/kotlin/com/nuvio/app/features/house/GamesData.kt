package com.nuvio.app.features.house

import androidx.compose.runtime.Immutable
import com.nuvio.app.features.addons.httpGetText
import com.nuvio.app.features.watched.WatchedClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject

/** [daily]: the service answers one day at a time; the others answer the next events at once. */
enum class Sport(val label: String, val path: String, val daily: Boolean) {
    SOCCER("Futebol", "soccer/all", true),
    ON_TV("Ao vivo na TV", "", false),
    BASKETBALL("Basquete", "basketball/nba", true),
    NFL("Futebol americano", "football/nfl", false),
    F1("Fórmula 1", "racing/f1", false),
    MMA("UFC", "mma/ufc", false),
    HOCKEY("Hóquei", "hockey/nhl", true),
    BASEBALL("Beisebol", "baseball/mlb", true)
}

enum class GameState { UPCOMING, LIVE, FINISHED }

@Immutable
data class Team(val name: String, val fullName: String, val logo: String?, val score: String?)

@Immutable
data class Game(
    val id: String,
    val sport: Sport,
    val league: String,
    val leagueRank: Int,
    /** Milliseconds. */
    val start: Long,
    val title: String,
    val home: Team?,
    val away: Team?,
    val state: GameState,
    val clock: String?,
    /** Where this competition is usually shown in Brazil; not a schedule for this one game. */
    val broadcasters: List<String>,
    /** Channels that have this very game on their schedule. */
    val onAir: List<EpgProgram> = emptyList(),
    /** False when the schedule of the channels does not reach this day yet. */
    val scheduleKnown: Boolean = false
)

private data class League(val name: String, val broadcasters: List<String>)

internal object GamesRepository {
    private const val SCHEDULE_EDGE_MS = 6L * 60 * 60 * 1000

    /** Null when the service could not be reached at all. */
    suspend fun load(sport: Sport): List<Game>? = withContext(Dispatchers.Default) {
        val now = WatchedClock.nowEpochMs()
        val guide = Epg.load()
        if (sport == Sport.ON_TV) {
            if (guide.until == 0L) return@withContext null
            return@withContext GameBroadcasts.liveOnTv(guide, now)
        }
        val today = HouseTime.localDay(now)
        val queries = if (sport.daily) {
            // One day before, because the service counts days by the clock of New York.
            (-1L..6L).map { "&limit=300&dates=" + HouseTime.compact(today + it) }
        } else {
            listOf("")
        }
        val gate = Semaphore(3)
        val answers = coroutineScope {
            queries.map { query -> async { gate.withPermit { request(sport, query) } } }.awaitAll()
        }
        if (answers.all { it == null }) return@withContext null
        answers.filterNotNull()
            .flatMap { parse(sport, it) }
            .distinctBy { it.id }
            .filter { HouseTime.localDay(it.start) >= today }
            .sortedWith(compareBy({ HouseTime.localDay(it.start) }, { it.leagueRank }, { it.start }))
            .map { game ->
                game.copy(
                    onAir = GameBroadcasts.find(game, guide),
                    scheduleKnown = game.start < guide.until - SCHEDULE_EDGE_MS,
                )
            }
    }

    private suspend fun request(sport: Sport, query: String): JsonObject? = try {
        parseObject(
            httpGetText("https://site.api.espn.com/apis/site/v2/sports/${sport.path}/scoreboard?lang=pt&region=br$query")
        )
    } catch (error: CancellationException) {
        throw error
    } catch (_: Throwable) {
        null
    }

    private fun parse(sport: Sport, answer: JsonObject): List<Game> {
        val games = answer.items("events").mapNotNull { event ->
            runCatching { parseEvent(sport, event) }.getOrNull()
        }
        if (sport.daily || sport == Sport.NFL) return games
        // Races and fights further ahead only come in the calendar.
        val known = games.map { it.title }.toSet()
        val calendar = answer.items("leagues").firstOrNull()?.items("calendar").orEmpty()
            .mapNotNull { entry ->
                val title = entry.text("label") ?: return@mapNotNull null
                val start = entry.text("startDate")?.let(::parseDate) ?: return@mapNotNull null
                Game(
                    id = "${sport.name}:$title:$start",
                    sport = sport,
                    league = sport.label,
                    leagueRank = 0,
                    start = start,
                    title = title,
                    home = null,
                    away = null,
                    state = GameState.UPCOMING,
                    clock = null,
                    broadcasters = broadcastersOf(sport)
                )
            }
            .filter { it.title !in known }
        return games + calendar
    }

    private fun parseEvent(sport: Sport, event: JsonObject): Game? {
        val competitions = event.items("competitions")
        // For a race weekend, show the next session that has not finished.
        val competition = if (sport == Sport.F1) {
            competitions.firstOrNull { it.child("status")?.child("type")?.text("state") != "post" }
                ?: competitions.lastOrNull()
        } else {
            competitions.firstOrNull()
        }
        val date = (if (sport == Sport.F1) competition?.text("date") else null) ?: event.text("date") ?: return null
        val status = (if (sport == Sport.F1) competition else event)?.child("status")
            ?: event.child("status")
        val teams = if (sport == Sport.F1 || sport == Sport.MMA) {
            emptyList()
        } else {
            competition?.items("competitors").orEmpty()
        }
        fun team(side: String): Team? = teams.firstOrNull { it.text("homeAway") == side }?.let { entry ->
            val team = entry.child("team") ?: return@let null
            Team(
                name = team.text("shortDisplayName") ?: team.text("displayName") ?: return@let null,
                fullName = team.text("displayName").orEmpty(),
                logo = team.text("logo"),
                score = entry.text("score")
            )
        }
        val leagueId = Regex("l:(\\d+)").find(event.text("uid").orEmpty())?.groupValues?.get(1)
        val league = LEAGUES[leagueId].takeIf { sport == Sport.SOCCER }
        val session = competition?.child("type")?.text("abbreviation")
            ?.takeIf { sport == Sport.F1 }?.let { SESSIONS[it] ?: it }
        return Game(
            id = "${sport.name}:${event.text("id")}",
            sport = sport,
            league = when {
                sport != Sport.SOCCER -> session ?: sport.label
                league != null -> league.name
                else -> competition?.text("altGameNote")?.substringBefore(',') ?: "Futebol"
            },
            leagueRank = if (sport == Sport.SOCCER) {
                LEAGUES.keys.indexOf(leagueId).let { if (it < 0) LEAGUES.size else it }
            } else {
                0
            },
            start = parseDate(date) ?: return null,
            title = event.text("name") ?: event.text("shortName").orEmpty(),
            home = team("home"),
            away = team("away"),
            state = when (status?.child("type")?.text("state")) {
                "in" -> GameState.LIVE
                "post" -> GameState.FINISHED
                else -> GameState.UPCOMING
            },
            clock = status?.text("displayClock"),
            broadcasters = if (sport == Sport.SOCCER) league?.broadcasters.orEmpty() else broadcastersOf(sport)
        )
    }

    private fun broadcastersOf(sport: Sport): List<String> = when (sport) {
        Sport.BASKETBALL -> listOf("ESPN", "Disney+", "Prime Video")
        Sport.NFL -> listOf("ESPN", "SporTV", "Disney+", "ge tv")
        Sport.F1 -> listOf("Globo", "SporTV")
        Sport.MMA -> listOf("Paramount+")
        else -> emptyList()
    }

    private fun parseDate(text: String): Long? = HouseTime.parse(text)

        /** In the order they are shown. Broadcasters checked in December 2026. */
    private val LEAGUES: Map<String, League> = linkedMapOf(
            "630" to League("Brasileirão Série A", listOf("Globo", "SporTV", "Premiere", "Record", "CazéTV", "Prime Video")),
            "783" to League("Libertadores", listOf("Globo", "ESPN", "SporTV", "Paramount+", "Disney+")),
            "8306" to League("Copa do Brasil", listOf("Globo", "SporTV", "Premiere", "ESPN", "Prime Video")),
            "5454" to League("Sul-Americana", listOf("ESPN", "Disney+")),
            "8207" to League("Paulistão", listOf("Record", "CazéTV", "TNT", "HBO Max")),
            "2265" to League("Carioca", listOf("Globo", "SporTV", "Premiere", "ge tv")),
            "19721" to League("Supercopa do Brasil", emptyList()),
            "10872" to League("Mineiro", emptyList()),
            "2272" to League("Gaúcho", emptyList()),
            "775" to League("Champions League", listOf("TNT", "Space", "SBT", "HBO Max")),
            "700" to League("Premier League", listOf("ESPN", "Disney+", "CazéTV")),
            "740" to League("La Liga", listOf("CazéTV")),
            "730" to League("Campeonato Italiano", listOf("ESPN", "Disney+", "SportyNet")),
            "720" to League("Bundesliga", listOf("SportyNet", "Xsports", "Jovem Pan")),
            "710" to League("Ligue 1", listOf("CazéTV", "Xsports")),
            "776" to League("Europa League", emptyList()),
            "4007" to League("Brasileirão Série B", emptyList()),
            "715" to League("Campeonato Português", emptyList()),
            "745" to League("Campeonato Argentino", emptyList()),
            "21231" to League("Campeonato Saudita", emptyList()),
            "770" to League("MLS", emptyList()),
            "3918" to League("Copa da Inglaterra", emptyList()),
            "3922" to League("Amistoso de seleções", emptyList()),
            "5501" to League("Mundial de Clubes", emptyList())
        )
    private val SESSIONS = mapOf(
            "FP1" to "Treino livre 1", "FP2" to "Treino livre 2", "FP3" to "Treino livre 3",
            "Qual" to "Classificação", "Race" to "Corrida"
        )
}
