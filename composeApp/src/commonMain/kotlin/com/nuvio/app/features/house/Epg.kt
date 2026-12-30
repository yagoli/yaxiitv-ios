package com.nuvio.app.features.house

import androidx.compose.runtime.Immutable
import com.nuvio.app.features.addons.httpRequestRaw
import com.nuvio.app.features.watched.WatchedClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

@Immutable
data class EpgProgram(
    val channelKey: String,
    val channelName: String,
    val start: Long,
    val end: Long,
    val title: String,
    /** Lower case, no accents or punctuation, for comparing. */
    val plainTitle: String,
    val live: Boolean,
    val sport: Boolean
) {
    val replay: Boolean
        get() = plainTitle.startsWith("vt ") || plainTitle.startsWith("compacto") ||
            plainTitle.startsWith("melhores") || plainTitle.contains("reprise")
}

/** What each Brazilian channel shows, from a few hours ago to some days ahead. */
@Immutable
class Guide(private val byChannel: Map<String, List<EpgProgram>>) {
    val until: Long = byChannel.values.maxOfOrNull { it.lastOrNull()?.end ?: 0L } ?: 0L

    /** Everything that can be a match, a race or a fight. */
    val events: List<EpgProgram> = byChannel.values.flatten().filter { program ->
        !program.replay && (
            program.live || program.plainTitle.contains(" x ") || program.plainTitle.contains(" vs ") ||
                program.plainTitle.contains("ufc") || program.plainTitle.contains("formula 1")
            )
    }

    fun nowAndNext(channelKey: String, now: Long): Pair<EpgProgram?, EpgProgram?> {
        val programs = byChannel[channelKey] ?: return null to null
        val current = programs.lastOrNull { it.start <= now && now < it.end }
        return current to programs.firstOrNull { it.start > now }
    }
}

internal object Epg {
    private const val BASE_URL = "https://epgshare01.online/epgshare01/"
    private const val MAX_AGE_MS = 3L * 60 * 60 * 1000
    private const val RETRY_MS = 2L * 60 * 1000
    private const val MAX_BYTES = 40 * 1024 * 1024

    /** The second one first: it has the cleaner channel names. */
    private val SOURCES = listOf("epg_ripper_BR2.xml.gz", "epg_ripper_BR1.xml.gz")

    private val mutex = Mutex()
    private var guide = Guide(emptyMap())
    private var readAt = 0L

    /** The last good guide when a new one cannot be read; an empty one when there was never any. */
    suspend fun load(): Guide = mutex.withLock {
        val now = WatchedClock.nowEpochMs()
        val wait = if (guide.until == 0L) RETRY_MS else MAX_AGE_MS
        if (now - readAt < wait) return@withLock guide
        val fresh = withContext(Dispatchers.Default) { read(now) }
        readAt = now
        if (fresh.until > 0L) guide = fresh
        guide
    }

    private suspend fun read(now: Long): Guide {
        val parser = GuideParser(now)
        SOURCES.forEach { source ->
            try {
                val answer = httpRequestRaw(
                    method = "GET",
                    url = BASE_URL + source,
                    headers = emptyMap(),
                    body = "",
                    maxResponseBodyBytes = MAX_BYTES,
                )
                if (answer.status == 200) parser.read(answer.bodyBytes)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Throwable) {
                // One of the two lists is enough.
            }
        }
        return parser.guide()
    }
}

/** Reads XMLTV piece by piece, keeping only the days that matter. */
internal class GuideParser(private val now: Long) {
    private val names = HashMap<String, String>()
    private val programs = HashMap<String, MutableList<EpgProgram>>()
    private val keyOfId = HashMap<String, String>()
    private var pendingBytes = ByteArray(0)
    private var pendingText = ""

    fun read(data: ByteArray) {
        keyOfId.clear()
        pendingBytes = ByteArray(0)
        pendingText = ""
        val zipped = data.size > 2 && data[0] == 0x1f.toByte() && data[1] == 0x8b.toByte()
        if (zipped) gunzip(data, ::feed) else feed(data, data.size)
    }

    fun guide(): Guide = Guide(
        programs.mapValues { (_, list) -> list.sortedBy { it.start }.distinctBy { it.start to it.plainTitle } }
    )

    fun feed(part: ByteArray, size: Int) {
        val bytes = pendingBytes + part.copyOf(size)
        // Cuts after a '>', which is never in the middle of an accented letter.
        var cut = bytes.size
        while (cut > 0 && bytes[cut - 1] != '>'.code.toByte()) cut--
        if (cut == 0) {
            pendingBytes = bytes
            return
        }
        pendingBytes = bytes.copyOfRange(cut, bytes.size)
        pendingText = parse(pendingText + bytes.decodeToString(0, cut))
    }

    /** Returns what is left without its closing tag. */
    private fun parse(text: String): String {
        var position = 0
        var channel = text.indexOf("<channel ")
        var programme = text.indexOf("<programme ")
        while (channel >= 0 || programme >= 0) {
            val isChannel = channel >= 0 && (programme < 0 || channel < programme)
            val start = if (isChannel) channel else programme
            val closing = if (isChannel) "</channel>" else "</programme>"
            val end = text.indexOf(closing, start)
            if (end < 0) return text.substring(start)
            position = end + closing.length
            if (isChannel) {
                readChannel(text.substring(start, end))
                channel = text.indexOf("<channel ", position)
            } else {
                readProgramme(text, start, end)
                programme = text.indexOf("<programme ", position)
            }
        }
        return ""
    }

    private fun readChannel(text: String) {
        val id = attribute(text, "id") ?: return
        val name = element(text, "display-name") ?: return
        val key = ChannelNames.key(name)
        keyOfId[id] = key
        if (key !in names) names[key] = ChannelNames.pretty(name)
    }

    private fun readProgramme(text: String, from: Int, to: Int) {
        val headEnd = text.indexOf('>', from)
        val head = text.substring(from, headEnd)
        val start = parseTime(attribute(head, "start"))
        val end = parseTime(attribute(head, "stop"))
        if (end <= start || end <= now - KEEP_PAST_MS || start >= now + KEEP_AHEAD_MS) return
        val key = attribute(head, "channel")?.let { keyOfId[it] } ?: return
        val body = text.substring(headEnd + 1, to)
        val title = element(body, "title") ?: return
        val plain = ChannelNames.plain(title)
        programs.getOrPut(key) { mutableListOf() } += EpgProgram(
            channelKey = key,
            channelName = names[key] ?: key,
            start = start,
            end = end,
            title = title.replace(LIVE_MARK, "").trim(),
            plainTitle = plain,
            live = plain.contains("ao vivo"),
            sport = CATEGORY.findAll(body).any { it.value.contains("esport", ignoreCase = true) },
        )
    }

    private fun attribute(tag: String, name: String): String? {
        val start = tag.indexOf("$name=\"")
        if (start < 0) return null
        val from = start + name.length + 2
        val end = tag.indexOf('"', from)
        return if (end < 0) null else unescape(tag.substring(from, end))
    }

    private fun element(text: String, name: String): String? {
        val open = text.indexOf("<$name")
        if (open < 0) return null
        val from = text.indexOf('>', open) + 1
        val end = text.indexOf("</$name>", from)
        return if (from <= 0 || end < 0) null else unescape(text.substring(from, end)).trim().takeIf { it.isNotEmpty() }
    }

    private fun unescape(text: String): String = if ('&' !in text) text else text
        .replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
        .replace("&apos;", "'").replace("&#39;", "'").replace("&amp;", "&")

    /** "20261230162000 -0300" */
    private fun parseTime(text: String?): Long {
        if (text == null || text.length < 14 || !text.take(14).all { it.isDigit() }) return 0L
        val day = HouseTime.dayOf(text.substring(0, 4).toInt(), text.substring(4, 6).toInt(), text.substring(6, 8).toInt())
        val seconds = text.substring(8, 10).toLong() * 3600 + text.substring(10, 12).toLong() * 60 +
            text.substring(12, 14).toLong()
        return day * HouseTime.DAY_MS + seconds * 1000 - HouseTime.zone(text.substring(14).trim())
    }

    private companion object {
        const val KEEP_PAST_MS = 4L * 60 * 60 * 1000
        const val KEEP_AHEAD_MS = 7L * 24 * 60 * 60 * 1000
        val LIVE_MARK = Regex("\\s*-\\s*ao vivo\\s*$", RegexOption.IGNORE_CASE)
        val CATEGORY = Regex("<category[^>]*>[^<]*")
    }
}
