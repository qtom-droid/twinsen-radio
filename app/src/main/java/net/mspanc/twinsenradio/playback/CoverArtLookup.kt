package net.mspanc.twinsenradio.playback

import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import net.mspanc.twinsenradio.data.StationRepository
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Looks up cover art for the track currently playing.
 *
 * How we know this is the right approach: the ICY stream **carries no artwork
 * at all** - it only ever carries text (StreamTitle and optionally StreamUrl).
 * Stations bolt cover art on client-side by querying an external catalogue.
 * Radio Nowy Swiat's web player does exactly what's below - its
 * `neoplayer-min.js` contains:
 *
 *     $.ajax({ url: `https://itunes.apple.com/search?term=${title} ${artist}&media=music` })
 *
 * The iTunes catalogue is free, needs no key or registration, and returns the
 * artwork address in the artworkUrl100 field, which can be swapped for a
 * higher resolution.
 *
 * Fallbacks in case hits are poor: MusicBrainz + Cover Art Archive (free,
 * slower), Deezer API (free), Last.fm and Spotify (require a key).
 */
object CoverArtLookup {

    private const val TAG = "CoverArt"
    private const val ENDPOINT = "https://itunes.apple.com/search"
    private const val MUSICBRAINZ = "https://musicbrainz.org/ws/2/recording"
    private const val COVER_ART = "https://coverartarchive.org"
    private const val MUSICBRAINZ_AGENT = "TwinsenRadio/0.1 (twinsen@mspanc.net)"

    /**
     * What we managed to find out about the track. Besides artwork, the
     * catalogue also knows the release name and year - which stations
     * usually don't provide.
     */
    data class TrackInfo(
        val artworkUrl: String?,
        val album: String?,
        val year: Int?,
        val isSingle: Boolean,
        /** Track duration from the catalogue; 0 when unknown. */
        val durationMs: Long = 0,
        /**
         * Title and artist **according to the catalogue**. Used to fix up the
         * text when a station shouts in all caps - see [TextCase.tidy].
         */
        val trackName: String? = null,
        val artistName: String? = null
    ) {
        /**
         * e.g. "Księga [2024]" or "singiel [2024]" (the literal produced below) -
         * or just "Księga" when [includeYear] is off.
         */
        fun albumLabel(includeYear: Boolean = true): String? {
            val name = when {
                isSingle -> "singiel"
                // AlbumNames goes first: the pressing note it removes is exactly
                // the part that made these lines too long for the dashboard, and
                // running TextCase over it afterwards means we never spend a
                // capitalisation decision on text nobody is going to see.
                !album.isNullOrBlank() -> TextCase.tidy(AlbumNames.shorten(album))
                else -> return null
            }
            return if (includeYear && year != null) "$name [$year]" else name
        }

        /**
         * Whether the tail provided by the station is the release name rather
         * than another artist.
         *
         * You can't tell this from the separator alone: RMF writes "Wiktoria
         * Kida / Księga" (artist and album), but it just as happily sends
         * "Shimza / AR/CO / Kasango" (three artists) or "Nico / Vinz" (a band
         * name that contains a slash). Only comparing against what the
         * catalogue knows about the track settles it.
         */
        fun tailIsAlbum(tail: String): Boolean {
            val a = album ?: return false
            return normalize(tail) == normalize(a)
        }

        /**
         * Whether the station gave the artist and title in reverse order.
         *
         * Not everyone sticks to the "Artist - Title" scheme. Jacaranda FM
         * broadcasts it backwards, as seen by sniffing the stream:
         *
         *   StreamTitle='THINKING ABOUT YOU - GOODLUCK'
         *   StreamTitle='WHAT'S LOVE GOT TO DO WITH IT - KYGO [+] TINA TURNER'
         *
         * You can't settle this from the text alone - "Nico / Vinz" could be
         * a band name or two words of a title. Only the catalogue can decide:
         * if what we took for the artist turns out to be the title there, and
         * what we took for the title turns out to be the artist, the fields
         * are swapped.
         *
         * This means stations don't need to be flagged by hand in
         * stations.json, nor guessed at - the fix follows from the data and
         * works for any station that broadcasts this way.
         *
         * Two questions, because one of them is not always answerable. On
         * `GIVE ME EVERYTHING - PITBULL [+] NE-YO [+] AFROJACK [+] NAYER`
         * (Jacaranda, 2026-09-08) the catalogue calls the track "Give Me
         * Everything (feat. Ne-Yo, Afrojack & Nayer)" - the station's half
         * against the catalogue's whole, so an exact comparison said no and
         * the car showed Pitbull as the title for the length of the song. The
         * suffix in brackets is the catalogue's own addition, so we compare
         * against the title with and without it; and independently we ask
         * whether the catalogue's artist is one of the names in what we took
         * for the title, which settles the same question from the other end.
         */
        fun looksSwapped(artist: String?, title: String?): Boolean {
            val a = normalize(artist.orEmpty())
            val t = normalize(title.orEmpty())
            if (a.isEmpty() || t.isEmpty()) return false

            // What we took for the artist is the track title in the catalogue,
            // and what we took for the title is not.
            val whole = normalize(trackName.orEmpty())
            val core = normalize(titleCore(trackName.orEmpty()))
            if (whole.isNotEmpty()) {
                val artistIsTitle = a == whole || a == core
                val titleIsTitle = t == whole || t == core
                if (artistIsTitle && !titleIsTitle) return true
            }

            // The catalogue's artist stands among the names in what we took for
            // the title, and nowhere in what we took for the artist. Compared
            // name by name rather than by substring: "Sia" occurs inside
            // "Anastasia", and that would be a swap declared on a coincidence.
            val catalogueArtist = normalize(artistName.orEmpty())
            if (catalogueArtist.isNotEmpty()) {
                val amongTitle = names(title.orEmpty()).any { it == catalogueArtist }
                val amongArtist = names(artist.orEmpty()).any { it == catalogueArtist }
                if (amongTitle && !amongArtist) return true
            }

            return false
        }

        /**
         * The track title without what the catalogue writes after it -
         * "(feat. ...)", "[Radio Edit]", "- Remastered 2011". A station sends
         * the bare title.
         */
        private fun titleCore(s: String): String =
            s.substringBefore(" (").substringBefore(" [").substringBefore(" - ")

        /**
         * The names in a field, as stations separate them: `[+]` (Jacaranda),
         * a slash (RMF), a comma, an ampersand, "feat"/"ft".
         */
        private fun names(s: String): List<String> =
            s.split(NAME_SEPARATOR)
                .map { normalize(it) }
                .filter { it.isNotEmpty() }

        private fun normalize(s: String) = s.lowercase()
            .replace(Regex("[^\\p{L}\\p{N}]"), "")
    }

    private val NAME_SEPARATOR =
        Regex("""\s*(\[\+\]|\+|/|,|&|\bfeat\.?\b|\bft\.?\b|\bvs\.?\b)\s*""", RegexOption.IGNORE_CASE)

    /**
     * The catalogue's answer, and whether it is final.
     *
     * [certain] is false when a source could not be asked - a timeout, no
     * network, a 503 - and none of the others found the track. Such an answer
     * says nothing about the track, only about the moment: in the garage on
     * 17.11.2026 it would have been remembered as "no cover" for as long as the
     * cache kept it. The caller asks again later; the cache never keeps it.
     */
    data class Answer(val info: TrackInfo?, val certain: Boolean)

    /** Small, bounded cache - in the car we cycle through just a few stations anyway. */
    private const val CACHE_LIMIT = 64
    private val cache = object : LinkedHashMap<String, TrackInfo?>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, TrackInfo?>) =
            size > CACHE_LIMIT
    }

    /**
     * Lookups under way, by track. A second question about the same track
     * waits for the first one's answer instead of asking the network again.
     *
     * Without it, "Coisa Quente - Edmundo (In the Mood)" (RNS, 17.11.2026) went
     * up with no cover although MusicBrainz has one: the song's own lookup ran
     * past the second it is waited for, the cover's lookup started next to it,
     * both reached MusicBrainz within a fraction of a second, and the one that
     * got a 503 answered first. The other one's cover went to the cache only
     * and appeared after a pause and resume, a minute and a half later.
     */
    private val inFlight = HashMap<String, Deferred<Answer>>()

    /**
     * Not the caller's scope: a caller that stops waiting (the song's one-second
     * window) must not take the lookup down with it - whoever asks next picks
     * it up, which is the whole point of [inFlight].
     */
    private val lookups = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * MusicBrainz answers one request a second per client and a 503 to the rest
     * (checked 17.11.2026: two at once, both 503; one alone, the recording).
     * One at a time, spaced, across all lookups.
     */
    private const val MUSICBRAINZ_INTERVAL_MS = 1_100L
    private const val MUSICBRAINZ_RETRY_MS = 2_000L
    private val musicBrainzTurn = Mutex()
    @Volatile private var musicBrainzLastMs = 0L

    /** A source answered, but not with the page we asked for. */
    private class HttpStatusException(val code: Int) : java.io.IOException("HTTP $code")

    /**
     * @param polishFirst ask the Polish iTunes store before the US one - for a
     *   Polish station. Without a country iTunes searches its US store, which
     *   doesn't carry a good part of Polish releases at all: "Jakub Skorupa -
     *   Pociagi towarowe" is 0 results there and the track, album and cover in
     *   the Polish one (30.10.2026, Radio 357). For a foreign station the US
     *   store comes first - the Australian stations' repertoire is found there.
     * @return the track data in [Answer.info], or null there if nothing was
     *   found. A certain "nothing" is cached too, so we don't keep re-querying
     *   for tracks that aren't in the catalogue (and there are plenty of those
     *   among Polish stations); an uncertain one never is.
     */
    suspend fun find(artist: String?, title: String?, polishFirst: Boolean = false): Answer {
        val a = artist?.trim().orEmpty()
        val t = title?.trim().orEmpty()
        if (t.isEmpty()) return Answer(null, certain = true)

        val key = "$a|$t".lowercase()
        val job = synchronized(cache) {
            if (cache.containsKey(key)) return Answer(cache[key], certain = true)
            inFlight[key] ?: lookups.async(start = CoroutineStart.LAZY) { lookUp(key, a, t, polishFirst) }.also { d ->
                // In the map before it starts, so a lookup that ends at once
                // cannot finish first and leave a dead entry behind - one that
                // would hand out its answer for ever.
                inFlight[key] = d
                d.invokeOnCompletion { synchronized(cache) { inFlight.remove(key) } }
                d.start()
            }
        }
        return job.await()
    }

    private suspend fun lookUp(key: String, a: String, t: String, polishFirst: Boolean): Answer {
        var result: TrackInfo? = null
        var failed = false
        for (store in if (polishFirst) listOf("PL", null) else listOf(null, "PL")) {
            val name = "iTunes ${store ?: "US"}"
            val asked = ask(name) { query("$a $t".trim(), country = store) }
            if (asked.isFailure) failed = true
            result = asked.getOrNull()?.let { ourTrackOrNull(a, t, it, name) }
            if (result != null) break
        }

        // iTunes has poor coverage of older Polish repertoire - "Czeslaw
        // Niemen - Lipowa lyzka" isn't there at all, while MusicBrainz knows
        // both the track and the release. We only query it when Apple
        // doesn't know the track.
        if (result == null && a.isNotEmpty()) {
            var asked = musicBrainz { ask("MusicBrainz") { queryMusicBrainz(a, t) } }
            if ((asked.exceptionOrNull() as? HttpStatusException)?.code == 503) {
                delay(MUSICBRAINZ_RETRY_MS)
                asked = musicBrainz { ask("MusicBrainz") { queryMusicBrainz(a, t) } }
            }
            if (asked.isFailure) failed = true
            result = asked.getOrNull()?.let { ourTrackOrNull(a, t, it, "MusicBrainz") }
        }

        // Found is found, whichever source failed on the way; nothing found is
        // only final when every source was actually asked.
        val certain = result != null || !failed
        if (certain) synchronized(cache) { cache[key] = result }
        Log.i(TAG, "'$a - $t' -> okladka=${result?.artworkUrl != null} album='${result?.albumLabel()}' pewne=$certain (najpierw ${if (polishFirst) "PL" else "US"})")
        return Answer(result, certain)
    }

    /**
     * One source asked once, written to the trace whatever came of it - before
     * this, a timeout and "not in the catalogue" both reached the file as the
     * same silence, and a garage with no signal looked like a missing record.
     */
    private inline fun ask(source: String, block: () -> TrackInfo?): Result<TrackInfo?> {
        val startedAt = SystemClock.elapsedRealtime()
        val outcome = runCatching(block)
        val error = outcome.exceptionOrNull()
        if (error != null) Log.w(TAG, "$source nie odpowiedzial: ${error.message}")
        Trace.write("katalog-zrodlo") {
            put("zrodlo", source)
            put("ms", SystemClock.elapsedRealtime() - startedAt)
            put(
                "wynik",
                when {
                    error != null -> "blad"
                    outcome.getOrNull() == null -> "brak"
                    else -> "jest"
                }
            )
            put("blad", error?.let { "${it.javaClass.simpleName}: ${it.message}" })
        }
        return outcome
    }

    /** Waits for MusicBrainz's turn - see [MUSICBRAINZ_INTERVAL_MS]. */
    private suspend fun <T> musicBrainz(block: () -> T): T = musicBrainzTurn.withLock {
        val wait = musicBrainzLastMs + MUSICBRAINZ_INTERVAL_MS - SystemClock.elapsedRealtime()
        if (wait > 0) delay(wait)
        try {
            block()
        } finally {
            musicBrainzLastMs = SystemClock.elapsedRealtime()
        }
    }

    /**
     * The answer, if it is about the question - see [TrackMatch].
     *
     * A rejection is written to the trace rather than only dropped, because
     * without it "the catalogue knows nothing about this track" and "the
     * catalogue answered about a different track" arrive in the file as the
     * same `znaleziono=false`, and those two call for opposite fixes: one is
     * the world, the other is us.
     */
    private fun ourTrackOrNull(
        artist: String,
        title: String,
        found: TrackInfo,
        source: String
    ): TrackInfo? {
        if (TrackMatch.plausible(artist, title, found.artistName, found.trackName)) return found
        Log.i(TAG, "$source odpowiedzial o czym innym: '$artist - $title' -> '${found.artistName} - ${found.trackName}'")
        Trace.write("katalog-odrzucony") {
            put("zrodlo", source)
            put("pytanieWykonawca", artist)
            put("pytanieUtwor", title)
            put("katalogWykonawca", found.artistName)
            put("katalogUtwor", found.trackName)
            put("album", found.album)
        }
        return null
    }

    /**
     * Fallback for tracks not found in iTunes. MusicBrainz is an open
     * database with much better coverage of Polish and older music; artwork
     * is taken from the linked Cover Art Archive.
     */
    private fun queryMusicBrainz(artist: String, title: String): TrackInfo? {
        val query = "artist:\"$artist\" AND recording:\"$title\""
        val url = "$MUSICBRAINZ?query=${URLEncoder.encode(query, "UTF-8")}&fmt=json&limit=1"
        val body = httpGet(url) ?: return null

        val recordings = JSONObject(body).optJSONArray("recordings") ?: return null
        if (recordings.length() == 0) return null
        val recording = recordings.getJSONObject(0)
        // Spelling according to the database - useful when a station shouts in all caps
        val catalogueTitle = recording.optString("title").ifBlank { null }
        val catalogueArtist = recording.optJSONArray("artist-credit")
            ?.optJSONObject(0)?.optString("name")?.ifBlank { null }
        val releases = recording.optJSONArray("releases") ?: return null
        if (releases.length() == 0) return null
        val release = releases.getJSONObject(0)

        val album = release.optString("title").ifBlank { null }
        val year = release.optString("date").take(4).toIntOrNull()
        val mbid = release.optString("id").ifBlank { null }

        // Cover Art Archive doesn't have artwork for everything, so we check
        // whether the address returns anything at all - otherwise we'd be
        // sending a dead link to the car. Only a clear "not here" drops it: a
        // check that failed on the way says nothing, and the download that
        // follows (see CoverImages) decides, with retries of its own.
        val art = mbid?.let { id ->
            val candidate = "$COVER_ART/release/$id/front-500"
            if (artMissing(candidate)) null else candidate
        }

        if (album == null && art == null) return null
        return TrackInfo(
            artworkUrl = art,
            album = album,
            year = year,
            isSingle = false,
            durationMs = 0,
            trackName = catalogueTitle,
            artistName = catalogueArtist
        )
    }

    private fun httpGet(url: String): String? {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8_000
            readTimeout = 8_000
            instanceFollowRedirects = true
            // MusicBrainz requires a recognizable User-Agent with contact info
            setRequestProperty("User-Agent", MUSICBRAINZ_AGENT)
        }
        try {
            // Not null: a 503 is MusicBrainz busy, not MusicBrainz knowing nothing.
            if (conn.responseCode != 200) throw HttpStatusException(conn.responseCode)
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    /** True only for a definite "no such picture" - see the call. */
    private fun artMissing(url: String): Boolean = runCatching {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "HEAD"
            connectTimeout = 6_000
            readTimeout = 6_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", MUSICBRAINZ_AGENT)
        }
        try {
            conn.responseCode == 404 || conn.responseCode == 410
        } finally {
            conn.disconnect()
        }
    }.getOrDefault(false)

    /** @param country an iTunes store (ISO code); null is the US one. */
    private fun query(term: String, country: String? = null): TrackInfo? {
        val url = "$ENDPOINT?term=${URLEncoder.encode(term, "UTF-8")}&media=music&entity=song&limit=1" +
            (country?.let { "&country=$it" } ?: "")
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8_000
            readTimeout = 8_000
            setRequestProperty("User-Agent", StationRepository.USER_AGENT)
        }
        try {
            if (conn.responseCode != 200) throw HttpStatusException(conn.responseCode)
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val results = JSONObject(body).optJSONArray("results") ?: return null
            if (results.length() == 0) return null
            val row = results.getJSONObject(0)

            // iTunes returns a 100x100 thumbnail; swapping it in the URL gives full size
            val art = row.optString("artworkUrl100").ifBlank { null }
                ?.replace("100x100bb", "600x600bb")

            val rawAlbum = row.optString("collectionName").ifBlank { null }
            // Singles are named "Title - Single" in the catalogue; in that
            // case the release name adds nothing, and it's better to just
            // write "singiel" outright.
            val isSingle = rawAlbum?.endsWith(" - Single", ignoreCase = true) == true ||
                row.optInt("trackCount", 0) == 1
            val album = rawAlbum?.removeSuffix(" - Single")?.removeSuffix(" - EP")

            val year = row.optString("releaseDate").take(4).toIntOrNull()
            val duration = row.optLong("trackTimeMillis", 0L)

            return TrackInfo(
                artworkUrl = art,
                album = album,
                year = year,
                isSingle = isSingle,
                durationMs = duration,
                trackName = row.optString("trackName").ifBlank { null },
                artistName = row.optString("artistName").ifBlank { null }
            )
        } finally {
            conn.disconnect()
        }
    }
}
