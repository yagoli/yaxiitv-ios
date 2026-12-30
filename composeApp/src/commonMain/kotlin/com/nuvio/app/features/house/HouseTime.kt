package com.nuvio.app.features.house

/** Dates without a library: days are counted from 1 January 1970. */
internal object HouseTime {
    const val DAY_MS = 86_400_000L
    private val ISO = Regex("(\\d{4})-(\\d{2})-(\\d{2})(?:[T ](\\d{2}):(\\d{2})(?::(\\d{2}))?(?:\\.\\d+)?\\s*(Z|[+-]\\d{2}:?\\d{2})?)?")
    private val WEEKDAYS = listOf(
        "Quinta-feira", "Sexta-feira", "Sábado", "Domingo", "Segunda-feira", "Terça-feira", "Quarta-feira"
    )
    private val MONTHS = listOf(
        "janeiro", "fevereiro", "março", "abril", "maio", "junho", "julho", "agosto", "setembro", "outubro",
        "novembro", "dezembro"
    )

    fun dayOf(year: Int, month: Int, day: Int): Long {
        val y = if (month <= 2) year - 1L else year.toLong()
        val era = y.floorDiv(400L)
        val yearOfEra = y - era * 400
        val dayOfYear = (153 * (month + (if (month > 2) -3 else 9)) + 2) / 5 + day - 1
        return era * 146_097 + yearOfEra * 365 + yearOfEra / 4 - yearOfEra / 100 + dayOfYear - 719_468
    }

    /** Year, month and day. */
    fun dateOf(epochDay: Long): Triple<Int, Int, Int> {
        val z = epochDay + 719_468
        val era = z.floorDiv(146_097L)
        val dayOfEra = z - era * 146_097
        val yearOfEra = (dayOfEra - dayOfEra / 1460 + dayOfEra / 36_524 - dayOfEra / 146_096) / 365
        val dayOfYear = dayOfEra - (365 * yearOfEra + yearOfEra / 4 - yearOfEra / 100)
        val shifted = (5 * dayOfYear + 2) / 153
        val month = (if (shifted < 10) shifted + 3 else shifted - 9).toInt()
        val year = yearOfEra + era * 400 + (if (month <= 2) 1 else 0)
        return Triple(year.toInt(), month, (dayOfYear - (153 * shifted + 2) / 5 + 1).toInt())
    }

    fun localDay(epochMs: Long): Long = (epochMs + utcOffsetMs(epochMs)).floorDiv(DAY_MS)

    /** "20:30" */
    fun hour(epochMs: Long): String {
        val minutes = (epochMs + utcOffsetMs(epochMs)).mod(DAY_MS) / 60_000
        return two(minutes / 60) + ":" + two(minutes % 60)
    }

    /** "20261230" */
    fun compact(epochDay: Long): String = dateOf(epochDay).let { (year, month, day) ->
        "$year${two(month.toLong())}${two(day.toLong())}"
    }

    /** "Hoje", "Amanhã" or "Sábado, 2 de janeiro". */
    fun dayLabel(epochDay: Long, today: Long): String = when (epochDay) {
        today -> "Hoje"
        today + 1 -> "Amanhã"
        else -> dateOf(epochDay).let { (_, month, day) ->
            "${WEEKDAYS[epochDay.mod(7L).toInt()]}, $day de ${MONTHS[month - 1]}"
        }
    }

    /** Milliseconds; a text with no time zone is taken as UTC. */
    fun parse(text: String?): Long? {
        val match = ISO.find(text ?: return null) ?: return null
        val part = match.groupValues
        val month = part[2].toInt()
        val day = part[3].toInt()
        if (month !in 1..12 || day !in 1..31) return null
        val time = (part[4].toLongOrNull() ?: 0L) * 3600 + (part[5].toLongOrNull() ?: 0L) * 60 +
            (part[6].toLongOrNull() ?: 0L)
        return dayOf(part[1].toInt(), month, day) * DAY_MS + time * 1000 - zone(part[7])
    }

    /** Local day of a release date; a date alone is that very day. */
    fun parseDay(text: String?): Long? {
        val epochMs = parse(text) ?: return null
        return if (text.orEmpty().trim().length <= 10) epochMs.floorDiv(DAY_MS) else localDay(epochMs)
    }

    /** "-0300" or "-03:00" in milliseconds. */
    fun zone(text: String): Long {
        val digits = text.filter { it.isDigit() }
        if (digits.length != 4) return 0L
        val size = (digits.take(2).toLong() * 60 + digits.drop(2).toLong()) * 60_000
        return if (text.startsWith("-")) -size else size
    }

    private fun two(value: Long): String = value.toString().padStart(2, '0')
}
