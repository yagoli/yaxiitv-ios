package com.nuvio.app.features.house

import kotlin.math.abs

/** Puts together the games and what the channels really have on their schedule. */
internal object GameBroadcasts {
    private const val START_TOLERANCE_MS = 75L * 60 * 1000
    private const val SAME_EVENT_MS = 20L * 60 * 1000

    /** Words too common to tell one team from another. */
    private val COMMON = setOf(
        "city", "united", "club", "clube", "real", "sporting", "atletico", "athletic", "saint", "state", "town",
        "rovers", "wanderers", "york", "angeles", "esporte", "futebol", "football", "deportivo", "nacional"
    )

    fun find(game: Game, guide: Guide): List<EpgProgram> {
        val start = game.start
        val found = when (game.sport) {
            Sport.F1 -> guide.events.filter {
                abs(it.start - start) <= START_TOLERANCE_MS && it.plainTitle.contains("formula 1")
            }
            Sport.MMA -> guide.events.filter { it.plainTitle.contains("ufc") && start in it.start until it.end }
            else -> {
                val home = game.home ?: return emptyList()
                val away = game.away ?: return emptyList()
                guide.events.filter {
                    abs(it.start - start) <= START_TOLERANCE_MS &&
                        mentions(it.plainTitle, home) && mentions(it.plainTitle, away)
                }
            }
        }
        return found.distinctBy { it.channelKey }
    }

    private fun mentions(title: String, team: Team): Boolean {
        val padded = " $title "
        return listOf(team.fullName, team.name).map(ChannelNames::plain).any { name ->
            name.isNotEmpty() && padded.contains(" $name ") ||
                name.split(' ').any { it.length >= 4 && it !in COMMON && padded.contains(" $it ") }
        }
    }

    /** Every live sport on the schedule, also the ones the scores service does not cover. */
    fun liveOnTv(guide: Guide, now: Long): List<Game> {
        val programs = guide.events
            .filter { it.live && it.sport }
            .groupBy { it.channelKey to it.plainTitle }
            .flatMap { (_, parts) -> joinParts(parts.sortedBy { it.start }) }
            .filter { it.end > now }
            .sortedBy { it.start }
        val events = mutableListOf<MutableList<EpgProgram>>()
        programs.forEach { program ->
            val same = events.firstOrNull { group ->
                abs(group.first().start - program.start) <= SAME_EVENT_MS && sameTitle(group.first(), program)
            }
            if (same != null) same += program else events += mutableListOf(program)
        }
        return events.map { group ->
            val longest = group.maxBy { it.title.length }
            val hasLeague = longest.title.contains(": ")
            Game(
                id = "tv:${longest.plainTitle}:${longest.start}",
                sport = Sport.ON_TV,
                league = if (hasLeague) longest.title.substringBeforeLast(": ") else "Ao vivo",
                leagueRank = 0,
                start = group.first().start,
                title = if (hasLeague) longest.title.substringAfterLast(": ") else longest.title,
                home = null,
                away = null,
                state = if (group.first().start <= now) GameState.LIVE else GameState.UPCOMING,
                clock = null,
                broadcasters = emptyList(),
                onAir = group.distinctBy { it.channelKey },
                scheduleKnown = true
            )
        }
    }

    private fun sameTitle(one: EpgProgram, other: EpgProgram): Boolean =
        one.plainTitle.endsWith(other.plainTitle) || other.plainTitle.endsWith(one.plainTitle)

    /** The guide cuts long broadcasts in pieces of one hour. */
    private fun joinParts(parts: List<EpgProgram>): List<EpgProgram> {
        val joined = mutableListOf<EpgProgram>()
        parts.forEach { part ->
            val last = joined.lastOrNull()
            if (last != null && part.start <= last.end + 5 * 60_000L) {
                joined[joined.lastIndex] = last.copy(end = maxOf(last.end, part.end))
            } else {
                joined += part
            }
        }
        return joined
    }
}
