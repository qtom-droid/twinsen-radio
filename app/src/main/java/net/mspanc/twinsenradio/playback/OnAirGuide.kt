package net.mspanc.twinsenradio.playback

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.mspanc.twinsenradio.data.StationRepository
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.MonthDay
import java.time.temporal.ChronoUnit

/** One entry of a station's programme guide. */
data class OnAirSlot(
    val start: LocalDateTime,
    val name: String,
    /** Who presents it, as the guide writes it; empty for a night of music. */
    val hosts: String,
    /** The full-size picture the guide shows next to it, if any. */
    val imageUrl: String?
)

/** What the dashboard is told about the programme on air right now. */
data class OnAir(
    val name: String,
    val hosts: String,
    /** The presenter's photo, once it is on the phone; null until then. */
    val photoUri: Uri?
)

/**
 * The programme on air - name, presenters, photo - for a station that
 * publishes a programme guide.
 *
 * Radio Nowy Swiat's own app shows this between tracks (30.10.2026, decompiled:
 * `AudioPlayerInfo.radio` falls back to the schedule item and its picture when
 * there is no song). Its source, `/api/Mobile/get_schedule_today`, wants a key
 * baked into that app; the same data is on the public `/ramowka` page, ten
 * days of it, so one fetch covers a long time.
 *
 * Radio 357 says it outright: `stream.radio357.pl/now/playing.json`, the
 * address its own web player polls (found in its `r357api.js`, 30.10.2026),
 * gives the programme on air with its presenters, a square photo, its length
 * and how far into it we are - and the next one's start and name. No key.
 * The same rules apply to both; only where the data comes from differs.
 *
 * Nothing here blocks: [current] answers from what is already known and starts
 * whatever is missing - the guide, a photo - in the background, calling
 * [onChange] when it lands so the dashboard can be redrawn.
 */
class OnAirGuide(
    private val context: Context,
    private val scope: CoroutineScope,
    private val onChange: () -> Unit
) {

    /**
     * Where a station's guide comes from, how to read it, and how long what was
     * read stays good: a ten-day guide for hours, a "what's on now" for minutes.
     */
    private class Source(
        val url: String,
        val refreshMs: Long,
        /** Whether the last good answer is kept on disk - see [fromDisk]. */
        val keep: Boolean,
        val read: (body: String, now: LocalDateTime) -> List<OnAirSlot>
    )

    private class Fetched(val slots: List<OnAirSlot>, val atMs: Long)

    private val fetched = HashMap<String, Fetched>()
    private var fetching: String? = null

    /** Failed fetches in a row, and when the next one may go - see [RETRY_STEPS_MS]. */
    private var failures = 0
    private var retryAtMs = 0L
    private var retryJob: Job? = null
    private val photosLoading = HashSet<String>()
    private var lastTraced: String? = null

    /**
     * What to show about the programme on [stationId] at [now]; null when the
     * station has no guide, the guide isn't in yet, or the news is on.
     *
     * @param trackPlaying a record is on; the news window only applies to a gap.
     * @param newsMinutes see [net.mspanc.twinsenradio.data.Prefs.newsMinutes].
     */
    fun current(stationId: String, now: LocalDateTime, trackPlaying: Boolean, newsMinutes: Int): OnAir? {
        val source = forStation(stationId) ?: return null
        val known = fetched[stationId]
        val stale = known == null || SystemClock.elapsedRealtime() - known.atMs > source.refreshMs
        val slot = known?.let { ProgrammeGuidePage.at(it.slots, now) }
        if (slot == null || stale) fetch(stationId, source)
        if (slot == null) return null

        val news = !trackPlaying && ProgrammeGuidePage.isNewsTime(now.toLocalTime(), newsMinutes)
        trace(stationId, slot, news)
        if (news) return null
        return OnAir(slot.name, slot.hosts, slot.imageUrl?.let(::photoUri))
    }

    /**
     * Whether something about [stationId]'s programme is still on its way - the
     * guide itself, or a presenter's photo. Joining a station between tracks
     * waits for it, so the picture goes up as the photo rather than as the logo
     * the photo replaces a moment later.
     */
    fun loading(stationId: String): Boolean =
        forStation(stationId) != null && (fetching == stationId || photosLoading.isNotEmpty())

    /** A new station - the next answer is traced even if it reads the same. */
    fun reset() {
        lastTraced = null
        failures = 0
        retryAtMs = 0L
        retryJob?.cancel()
    }

    /**
     * Fetches [stationId]'s guide, starting from the copy on disk when there is
     * nothing in memory.
     *
     * 17.11.2026: RNS started at 19:28 in an underground car park, the guide's
     * address did not resolve, and the next try was allowed only ten minutes
     * later - "Wagle" showed up at 19:38, half way through a song, with a guide
     * that had been read fine that morning. So the last good guide is kept on
     * disk (ten days of it - an evening-old copy is as good as a fresh one),
     * and a failure is tried again within seconds, then less and less often.
     * A failure is not an answer: nothing is replaced by it.
     */
    private fun fetch(stationId: String, source: Source) {
        if (fetching != null) return
        if (SystemClock.elapsedRealtime() < retryAtMs) return
        fetching = stationId
        scope.launch {
            if (source.keep && fetched[stationId] == null) {
                withContext(Dispatchers.IO) { fromDisk(stationId, source) }?.let { known ->
                    fetched[stationId] = known
                    onChange()
                }
            }
            val body = withContext(Dispatchers.IO) { download(source.url)?.toString(Charsets.UTF_8) }
            val slots = body?.let { runCatching { source.read(it, LocalDateTime.now()) }.getOrNull() }.orEmpty()
            fetching = null
            Trace.write("ramowka") {
                put("st", stationId)
                put("pozycji", slots.size)
                put("od", slots.firstOrNull()?.start?.toString())
                put("do", slots.lastOrNull()?.start?.toString())
                if (body == null) put("blad", true)
                if (slots.isEmpty()) put("proba", failures + 1)
            }
            if (slots.isEmpty()) {
                retryLater()
                return@launch
            }
            failures = 0
            retryAtMs = 0L
            fetched[stationId] = Fetched(slots, SystemClock.elapsedRealtime())
            if (source.keep && body != null) withContext(Dispatchers.IO) { toDisk(stationId, body) }
            onChange()
        }
    }

    /**
     * Asks again after the next of [RETRY_STEPS_MS]. [onChange] redraws the
     * dashboard, and the redraw asks [current], which fetches - so the retry
     * does not wait for the next minute tick, or for a tick that never comes
     * when no clock is shown.
     */
    private fun retryLater() {
        val wait = RETRY_STEPS_MS[failures.coerceAtMost(RETRY_STEPS_MS.size - 1)]
        failures++
        retryAtMs = SystemClock.elapsedRealtime() + wait
        retryJob?.cancel()
        retryJob = scope.launch {
            delay(wait + 50)
            onChange()
        }
    }

    private fun diskFile(stationId: String) = File(context.filesDir, "guide/$stationId.txt")

    /**
     * The guide as last read, aged by how long ago that was, so it is fetched
     * again as soon as it is due - but shown meanwhile.
     */
    private fun fromDisk(stationId: String, source: Source): Fetched? = runCatching {
        val file = diskFile(stationId)
        if (!file.isFile) return@runCatching null
        val slots = source.read(file.readText(Charsets.UTF_8), LocalDateTime.now())
        if (slots.isEmpty()) return@runCatching null
        val ageMs = (System.currentTimeMillis() - file.lastModified()).coerceAtLeast(0L)
        Trace.write("ramowka-dysk") {
            put("st", stationId)
            put("pozycji", slots.size)
            put("wiekMin", ageMs / 60_000L)
        }
        Fetched(slots, SystemClock.elapsedRealtime() - ageMs)
    }.onFailure { Log.w(TAG, "ramowka z dysku: ${it.message}") }.getOrNull()

    private fun toDisk(stationId: String, body: String) {
        runCatching {
            val file = diskFile(stationId)
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(body, Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                file.delete()
                tmp.renameTo(file)
            }
        }.onFailure { Log.w(TAG, "ramowka na dysk: ${it.message}") }
    }

    /**
     * The photo's local address, or null while it is still on its way.
     *
     * The guide's own pictures are 150 px thumbnails, soft on a head unit; the
     * originals are up to a couple of megabytes. So the original is fetched
     * once, scaled down to [SquareArt.SIZE] and kept - presenters come back every
     * week, and so does their photo.
     */
    private fun photoUri(url: String): Uri? {
        val file = photoFile(url)
        if (file.exists() && file.length() > 0) return LogoProvider.fileUri(context, "onair-${file.nameWithoutExtension}", file)
        if (photosLoading.add(url)) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) { savePhoto(url, file) }
                photosLoading.remove(url)
                if (ok) onChange()
            }
        }
        return null
    }

    private fun photoFile(url: String): File {
        val name = url.substringAfterLast('/').substringBefore('?').replace(Regex("[^A-Za-z0-9._-]"), "_")
        return File(File(context.filesDir, "onair").apply { mkdirs() }, name.substringBeforeLast('.') + ".jpg")
    }

    // The originals are wide banners with the face in the middle; the slot on
    // the head unit is square - see SquareArt.
    private fun savePhoto(url: String, file: File): Boolean = SquareArt.save(url, file)

    private fun download(url: String): ByteArray? = runCatching {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            setRequestProperty("User-Agent", StationRepository.USER_AGENT)
        }
        try {
            if (conn.responseCode != HttpURLConnection.HTTP_OK) null
            else conn.inputStream.use { it.readBytes() }
        } finally {
            conn.disconnect()
        }
    }.onFailure { Log.w(TAG, "$url: ${it.message}") }.getOrNull()

    /** Every change of programme, and of news against no news, goes into the trace. */
    private fun trace(stationId: String, slot: OnAirSlot, news: Boolean) {
        val key = "$stationId|${slot.start}|$news"
        if (key == lastTraced) return
        lastTraced = key
        Trace.write("audycja") {
            put("st", stationId)
            put("nazwa", slot.name)
            put("prowadzacy", slot.hosts)
            put("od", slot.start.toString())
            put("serwis", news)
        }
    }

    private fun forStation(stationId: String): Source? = when (stationId) {
        "rns" -> Source("https://nowyswiat.online/ramowka", GUIDE_REFRESH_MS, keep = true) { body, now ->
            ProgrammeGuidePage.parse(body, "https://nowyswiat.online/", now.toLocalDate())
        }
        // Only the programme on air, good for minutes: not worth keeping.
        "r357" -> Source("https://stream.radio357.pl/now/playing.json", NOW_REFRESH_MS, keep = false) { body, now ->
            R357NowPlaying.parse(body, now)
        }
        else -> null
    }

    companion object {
        private const val TAG = "OnAirGuide"
        private const val TIMEOUT_MS = 10_000

        /** The guide covers ten days; twice a day is plenty to catch late changes. */
        private const val GUIDE_REFRESH_MS = 12 * 3600_000L

        /**
         * "What's on now" knows only the programme on air and the next one's
         * name, so it is asked again often enough that a new programme's
         * presenters and photo follow its start within minutes.
         */
        private const val NOW_REFRESH_MS = 5 * 60_000L

        /**
         * How soon a fetch that failed is tried again, one step per failure in
         * a row, the last one repeating. Weak signal comes and goes within
         * seconds; a guide that is down for longer is not worth hammering.
         */
        private val RETRY_STEPS_MS = longArrayOf(15_000, 30_000, 60_000, 120_000, 300_000, 600_000)
    }
}

/**
 * Reads RNS's `/ramowka` page. Pure, so it can be checked against the page as
 * it really is.
 *
 * The page carries a strip of days (`<span class="rns-week-switcher-date">
 * 30.10</span>`) and, in the same order, one block per day of entries: start
 * time, programme, presenters, picture. The presenters' block also carries
 * the day's guests and topics after a "|", which are not presenters.
 */
object ProgrammeGuidePage {

    fun parse(html: String, base: String, today: LocalDate): List<OnAirSlot> {
        val days = Regex("""rns-week-switcher-date">\s*(\d{1,2})\.(\d{1,2})\s*<""").findAll(html)
            .map { dateNear(MonthDay.of(it.groupValues[2].toInt(), it.groupValues[1].toInt()), today) }
            .toList()
        val blocks = html.split("rns-switcher-grid-element").drop(1)
        return days.zip(blocks).flatMap { (day, block) ->
            block.split("rns-switcher-single").drop(1).mapNotNull { entry(day, it, base) }
        }.sortedBy { it.start }
    }

    /** The entry on air at [time]: the last one that has started, if it started today or yesterday. */
    fun at(slots: List<OnAirSlot>, time: LocalDateTime): OnAirSlot? =
        slots.lastOrNull { !it.start.isAfter(time) }
            ?.takeIf { ChronoUnit.HOURS.between(it.start, time) < MAX_SLOT_HOURS }

    /** Whether [time] falls in the first [minutes] of an hour - see Prefs.newsMinutes. */
    fun isNewsTime(time: LocalTime, minutes: Int): Boolean = minutes > 0 && time.minute < minutes

    private fun entry(day: LocalDate, html: String, base: String): OnAirSlot? {
        val time = Regex("""rns-switcher-time">\s*(\d{1,2}):(\d{2})""").find(html) ?: return null
        val name = Regex("""rns-switcher-title">(.*?)</h2>""", RegexOption.DOT_MATCHES_ALL).find(html)
            ?.let { text(it.groupValues[1]) }
            ?.takeIf { it.isNotEmpty() } ?: return null
        val hosts = Regex("""rns-switcher-names">(.*?)</div>""", RegexOption.DOT_MATCHES_ALL).find(html)
            ?.let { text(it.groupValues[1]).substringBefore('|').trim().trimEnd(',') }
            .orEmpty()
        // A programme without a picture of its own gets the site's placeholder
        // (Koncertowe granie, 31.10.2026) - the station's logo says that better.
        val image = Regex("""<img[^>]*src="([^"]+)"""").find(html)?.groupValues?.get(1)
            ?.takeUnless { "placeholder" in it }
            ?.let { original(it, base) }
        val start = day.atTime(time.groupValues[1].toInt(), time.groupValues[2].toInt())
        return OnAirSlot(start, name, hosts, image)
    }

    /** "userfiles/team/x-light_thumb_150x150.jpg?ts=1" -> the full picture behind the thumbnail. */
    private fun original(src: String, base: String): String {
        val path = src.substringBefore('?').replace(Regex("""_thumb_\d+x\d+(?=\.\w+$)"""), "")
        return if (path.startsWith("http")) path else base + path.removePrefix("/")
    }

    /** "30.10" in the year that puts it nearest to [today] - the guide spans New Year. */
    private fun dateNear(md: MonthDay, today: LocalDate): LocalDate =
        (today.year - 1..today.year + 1)
            .map { md.atYear(it) }
            .minBy { Math.abs(ChronoUnit.DAYS.between(today, it)) }

    private fun text(html: String): String =
        unescape(html.replace(Regex("<[^>]+>"), " ")).replace(Regex("\\s+"), " ").replace(" ,", ",").trim()

    private fun unescape(s: String): String =
        s.replace(Regex("&#(\\d+);")) { it.groupValues[1].toInt().toChar().toString() }
            .replace(Regex("&#x([0-9a-fA-F]+);")) { it.groupValues[1].toInt(16).toChar().toString() }
            .replace("&nbsp;", " ")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&amp;", "&")

    /** Longer than any programme RNS runs (Muzyka do rana is six hours). */
    private const val MAX_SLOT_HOURS = 8L
}

/**
 * Reads Radio 357's `now/playing.json`. Pure, so it can be checked against the
 * answer as it really is:
 *
 *     {"s":"Yazoo - Happy People", "p":{"n":"Zlodziej czasu",
 *      "a":"Marcin Cichonski", "t":"https://radio357.pl/cdn-cgi/image/
 *      w=660,h=660,fit=cover,.../zespol/cichy.png", "d":7200, "p":6258, ...},
 *      "n":{"t":"16:00", "n":"Popoludniowka w piatek"}}
 *
 * `p.d` is the programme's length and `p.p` how far into it we are, both in
 * seconds - so its start is worked out from them, not from the clock on their
 * server. The next programme comes as a slot of its own with only a name, so
 * the guide doesn't go on naming the old one between its end and the next ask.
 */
object R357NowPlaying {

    fun parse(json: String, now: LocalDateTime): List<OnAirSlot> {
        val root = org.json.JSONObject(json)
        val p = root.optJSONObject("p") ?: return emptyList()
        val name = p.optString("n").trim().takeIf { it.isNotEmpty() } ?: return emptyList()
        val start = now.minusSeconds(p.optLong("p", 0))
        val current = OnAirSlot(
            start = start,
            name = name,
            hosts = p.optString("a").trim(),
            // The square crop their player shows; the original, if it alone is there.
            imageUrl = p.optString("t").ifBlank { p.optJSONObject("c")?.optString("d").orEmpty() }.ifBlank { null }
        )
        val length = p.optLong("d", 0)
        val nextName = root.optJSONObject("n")?.optString("n")?.trim().orEmpty()
        if (length <= 0 || nextName.isEmpty()) return listOf(current)
        return listOf(current, OnAirSlot(start.plusSeconds(length), nextName, "", null))
    }
}
