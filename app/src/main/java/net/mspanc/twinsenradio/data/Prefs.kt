package net.mspanc.twinsenradio.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * App settings. Deliberately backed by SharedPreferences - the playback
 * service reads from it too, and writes are rare.
 */
class Prefs(context: Context) {

    private val sp: SharedPreferences =
        context.applicationContext.getSharedPreferences("twinsen_radio", Context.MODE_PRIVATE)

    /**
     * A mode where every metadata field gets its Polish field name shown
     * instead of its value.
     *
     * OFF by default. It was on until we knew which fields the head unit
     * actually renders - measured on 2026-08-11 (FINDINGS.md), so from now on
     * it's a tool for further experiments, not the default state.
     */
    var diagnosticMode: Boolean
        get() = sp.getBoolean(KEY_DIAG, false)
        set(v) = sp.edit { putBoolean(KEY_DIAG, v) }

    /**
     * Whether to strip ICY metadata while in diagnostic mode.
     *
     * OFF by default. Stripping gives fully deterministic labels, but takes
     * away the ability to see what and how often a station actually
     * broadcasts - which is its own interesting topic. ICY only overwrites
     * `title`, `station`, and `genre`; the fields Android Auto actually shows
     * (`displayTitle`, `subtitle`) stay ours.
     */
    var stripIcyInDiagnostic: Boolean
        get() = sp.getBoolean(KEY_STRIP_ICY, false)
        set(v) = sp.edit { putBoolean(KEY_STRIP_ICY, v) }

    /**
     * How the programme and its presenters are joined on one line - a position
     * in [net.mspanc.twinsenradio.data.HostsJoin]. A probe for the AID, which
     * wraps that line by itself; the dot until the car says otherwise.
     */
    var hostsJoin: Int
        get() = sp.getInt(KEY_HOSTS_JOIN, 0)
        set(v) = sp.edit { putInt(KEY_HOSTS_JOIN, v) }

    /** Whether to append the API field name to the Polish label, e.g. "TYTUL<title>". */
    var diagnosticShowApiName: Boolean
        get() = sp.getBoolean(KEY_DIAG_API, false)
        set(v) = sp.edit { putBoolean(KEY_DIAG_API, v) }

    /**
     * Whether a drive is recorded to a file (see [net.mspanc.twinsenradio.playback.Trace]).
     * On by default: the screens worth studying are in the car, and a drive
     * that was not recorded cannot be gone back to.
     */
    var traceEnabled: Boolean
        get() = sp.getBoolean(KEY_TRACE, true)
        set(v) = sp.edit { putBoolean(KEY_TRACE, v) }

    /** Presentation scheme for folders in Android Auto (see [ContentStyle]). */
    var browsableStyle: Int
        get() = sp.getInt(KEY_STYLE_BROWSABLE, ContentStyle.CATEGORY_LIST)
        set(v) = sp.edit { putInt(KEY_STYLE_BROWSABLE, v) }

    /** Presentation scheme for stations in Android Auto. */
    var playableStyle: Int
        get() = sp.getInt(KEY_STYLE_PLAYABLE, ContentStyle.LIST)
        set(v) = sp.edit { putInt(KEY_STYLE_PLAYABLE, v) }

    /**
     * Content of the successive description lines. Numbered like on the AID,
     * top to bottom - see the comment in [Presentation], which explains which
     * line goes into which metadata field and why they can't be split between
     * the AID and the head unit screen.
     */
    var lineTop: Int
        get() = sp.getInt(KEY_LINE_TOP, Presentation.DEFAULT_PLAYING.top.primary.ordinal)
        set(v) = sp.edit { putInt(KEY_LINE_TOP, v) }

    var lineMiddle: Int
        get() = sp.getInt(KEY_LINE_MIDDLE, Presentation.DEFAULT_PLAYING.middle.primary.ordinal)
        set(v) = sp.edit { putInt(KEY_LINE_MIDDLE, v) }

    var lineBottom: Int
        get() = sp.getInt(KEY_LINE_BOTTOM, Presentation.DEFAULT_PLAYING.bottom.primary.ordinal)
        set(v) = sp.edit { putInt(KEY_LINE_BOTTOM, v) }

    /**
     * The same three lines for the state where no track is playing.
     *
     * Separate keys rather than a migration of the old ones: the two states
     * want different things, and silently reinterpreting somebody's "Tytuł
     * utworu" as a between-tracks choice would be a guess about their taste.
     * An upgrade therefore keeps its playing layout and starts from
     * [Presentation.DEFAULT_IDLE] for the gaps.
     */
    var lineTopIdle: Int
        get() = sp.getInt(KEY_LINE_TOP_IDLE, Presentation.DEFAULT_IDLE.top.primary.ordinal)
        set(v) = sp.edit { putInt(KEY_LINE_TOP_IDLE, v) }

    var lineMiddleIdle: Int
        get() = sp.getInt(KEY_LINE_MIDDLE_IDLE, Presentation.DEFAULT_IDLE.middle.primary.ordinal)
        set(v) = sp.edit { putInt(KEY_LINE_MIDDLE_IDLE, v) }

    var lineBottomIdle: Int
        get() = sp.getInt(KEY_LINE_BOTTOM_IDLE, Presentation.DEFAULT_IDLE.bottom.primary.ordinal)
        set(v) = sp.edit { putInt(KEY_LINE_BOTTOM_IDLE, v) }

    /**
     * The second half of each line - see [LineSpec].
     *
     * Absent means [LineContent.EMPTY] for every line that had no second half
     * before, which is all of them: an upgrade therefore changes nothing until
     * something is actually picked here.
     */
    var lineTop2: Int
        get() = sp.getInt(KEY_LINE_TOP_2, Presentation.DEFAULT_PLAYING.top.secondary.ordinal)
        set(v) = sp.edit { putInt(KEY_LINE_TOP_2, v) }

    var lineMiddle2: Int
        get() = sp.getInt(KEY_LINE_MIDDLE_2, Presentation.DEFAULT_PLAYING.middle.secondary.ordinal)
        set(v) = sp.edit { putInt(KEY_LINE_MIDDLE_2, v) }

    var lineBottom2: Int
        get() = sp.getInt(KEY_LINE_BOTTOM_2, Presentation.DEFAULT_PLAYING.bottom.secondary.ordinal)
        set(v) = sp.edit { putInt(KEY_LINE_BOTTOM_2, v) }

    var lineTopIdle2: Int
        get() = sp.getInt(KEY_LINE_TOP_IDLE_2, Presentation.DEFAULT_IDLE.top.secondary.ordinal)
        set(v) = sp.edit { putInt(KEY_LINE_TOP_IDLE_2, v) }

    var lineMiddleIdle2: Int
        get() = sp.getInt(KEY_LINE_MIDDLE_IDLE_2, Presentation.DEFAULT_IDLE.middle.secondary.ordinal)
        set(v) = sp.edit { putInt(KEY_LINE_MIDDLE_IDLE_2, v) }

    var lineBottomIdle2: Int
        get() = sp.getInt(KEY_LINE_BOTTOM_IDLE_2, Presentation.DEFAULT_IDLE.bottom.secondary.ordinal)
        set(v) = sp.edit { putInt(KEY_LINE_BOTTOM_IDLE_2, v) }

    /**
     * What fills the picture slot, per state - see [ArtContent].
     *
     * The defaults translate the three settings this replaced, so an upgrade
     * keeps looking the way it looked. Read-only translation, never written
     * back: the old keys stay where they are until the first save, and a
     * half-migrated file is worse than none.
     */
    var artPlaying: Int
        get() = sp.getInt(KEY_ART_PLAYING, legacyArt(idle = false).ordinal)
        set(v) = sp.edit { putInt(KEY_ART_PLAYING, v) }

    var artIdle: Int
        get() = sp.getInt(KEY_ART_IDLE, legacyArt(idle = true).ordinal)
        set(v) = sp.edit { putInt(KEY_ART_IDLE, v) }

    /**
     * The old clock face plus the old "always" switch, expressed as the new
     * per-state choice.
     *
     * The switch meant "clock even when a cover was found". So with it on, both
     * states were a clock; with it off, only the state without a cover was -
     * which in practice is the one between tracks.
     */
    private fun legacyArt(idle: Boolean): ArtContent {
        val face = ClockFace.at(sp.getInt(KEY_CLOCK_FACE, ClockFace.NONE.ordinal))
        val clock = when (face) {
            ClockFace.DIGITAL -> ArtContent.CLOCK_DIGITAL
            ClockFace.ANALOG -> ArtContent.CLOCK_ANALOG
            ClockFace.NONE -> null
        } ?: return if (idle) ArtContent.LOGO else ArtContent.COVER
        val always = sp.getBoolean(KEY_CLOCK_ALWAYS, false)
        return if (idle || always) clock else ArtContent.COVER
    }

    /**
     * The phone's playback screen - see [PhoneLayout]. Keys of its own: absent,
     * they are the screen as it was, [PhoneLayout.DEFAULT].
     */
    private fun phoneLine(key: String, default: LineContent): Int = sp.getInt(key, default.ordinal)

    var phoneTop: Int
        get() = phoneLine(KEY_PHONE_TOP, PhoneLayout.DEFAULT_PLAYING.top.primary)
        set(v) = sp.edit { putInt(KEY_PHONE_TOP, v) }

    var phoneTop2: Int
        get() = phoneLine(KEY_PHONE_TOP_2, PhoneLayout.DEFAULT_PLAYING.top.secondary)
        set(v) = sp.edit { putInt(KEY_PHONE_TOP_2, v) }

    var phoneMiddle: Int
        get() = phoneLine(KEY_PHONE_MIDDLE, PhoneLayout.DEFAULT_PLAYING.middle.primary)
        set(v) = sp.edit { putInt(KEY_PHONE_MIDDLE, v) }

    var phoneMiddle2: Int
        get() = phoneLine(KEY_PHONE_MIDDLE_2, PhoneLayout.DEFAULT_PLAYING.middle.secondary)
        set(v) = sp.edit { putInt(KEY_PHONE_MIDDLE_2, v) }

    var phoneBottom: Int
        get() = phoneLine(KEY_PHONE_BOTTOM, PhoneLayout.DEFAULT_PLAYING.bottom.primary)
        set(v) = sp.edit { putInt(KEY_PHONE_BOTTOM, v) }

    var phoneBottom2: Int
        get() = phoneLine(KEY_PHONE_BOTTOM_2, PhoneLayout.DEFAULT_PLAYING.bottom.secondary)
        set(v) = sp.edit { putInt(KEY_PHONE_BOTTOM_2, v) }

    var phoneTopIdle: Int
        get() = phoneLine(KEY_PHONE_TOP_IDLE, PhoneLayout.DEFAULT_IDLE.top.primary)
        set(v) = sp.edit { putInt(KEY_PHONE_TOP_IDLE, v) }

    var phoneTopIdle2: Int
        get() = phoneLine(KEY_PHONE_TOP_IDLE_2, PhoneLayout.DEFAULT_IDLE.top.secondary)
        set(v) = sp.edit { putInt(KEY_PHONE_TOP_IDLE_2, v) }

    var phoneMiddleIdle: Int
        get() = phoneLine(KEY_PHONE_MIDDLE_IDLE, PhoneLayout.DEFAULT_IDLE.middle.primary)
        set(v) = sp.edit { putInt(KEY_PHONE_MIDDLE_IDLE, v) }

    var phoneMiddleIdle2: Int
        get() = phoneLine(KEY_PHONE_MIDDLE_IDLE_2, PhoneLayout.DEFAULT_IDLE.middle.secondary)
        set(v) = sp.edit { putInt(KEY_PHONE_MIDDLE_IDLE_2, v) }

    var phoneBottomIdle: Int
        get() = phoneLine(KEY_PHONE_BOTTOM_IDLE, PhoneLayout.DEFAULT_IDLE.bottom.primary)
        set(v) = sp.edit { putInt(KEY_PHONE_BOTTOM_IDLE, v) }

    var phoneBottomIdle2: Int
        get() = phoneLine(KEY_PHONE_BOTTOM_IDLE_2, PhoneLayout.DEFAULT_IDLE.bottom.secondary)
        set(v) = sp.edit { putInt(KEY_PHONE_BOTTOM_IDLE_2, v) }

    /**
     * How the presenters are written - see [HostsFormat]. The dashboard starts
     * at initials, which is what its middle line asked for (17.11.2026); the
     * phone, with room to spare, at the names in full.
     */
    var hostsFormatCar: Int
        get() = sp.getInt(KEY_HOSTS_FORMAT_CAR, HostsFormat.INITIALS.ordinal)
        set(v) = sp.edit { putInt(KEY_HOSTS_FORMAT_CAR, v) }

    var hostsFormatPhone: Int
        get() = sp.getInt(KEY_HOSTS_FORMAT_PHONE, HostsFormat.FULL.ordinal)
        set(v) = sp.edit { putInt(KEY_HOSTS_FORMAT_PHONE, v) }

    /**
     * Seconds each presenter stays up in [HostsFormat.ROTATE], per screen.
     * Stored as the value itself, so the list of choices can change.
     */
    var hostsRotateCarSeconds: Int
        get() = sp.getInt(KEY_HOSTS_ROTATE_CAR, HOSTS_ROTATE_DEFAULT)
        set(v) = sp.edit { putInt(KEY_HOSTS_ROTATE_CAR, v) }

    var hostsRotatePhoneSeconds: Int
        get() = sp.getInt(KEY_HOSTS_ROTATE_PHONE, HOSTS_ROTATE_DEFAULT)
        set(v) = sp.edit { putInt(KEY_HOSTS_ROTATE_PHONE, v) }

    /** One stored line, with a retired composite unfolded - see LineContent.RETIRED. */
    private fun spec(primary: Int, secondary: Int): LineSpec =
        LineContent.expandedBy(LineContent.at(primary), LineContent.at(secondary))

    /** The full set of description settings, assembled from the above. */
    val presentation: Presentation
        get() = Presentation(
            playing = LineSet(
                top = spec(lineTop, lineTop2),
                middle = spec(lineMiddle, lineMiddle2),
                bottom = spec(lineBottom, lineBottom2)
            ),
            idle = LineSet(
                top = spec(lineTopIdle, lineTopIdle2),
                middle = spec(lineMiddleIdle, lineMiddleIdle2),
                bottom = spec(lineBottomIdle, lineBottomIdle2)
            ),
            artPlaying = ArtContent.at(artPlaying),
            artIdle = ArtContent.at(artIdle),
            phone = PhoneLayout(
                playing = LineSet(
                    top = spec(phoneTop, phoneTop2),
                    middle = spec(phoneMiddle, phoneMiddle2),
                    bottom = spec(phoneBottom, phoneBottom2)
                ),
                idle = LineSet(
                    top = spec(phoneTopIdle, phoneTopIdle2),
                    middle = spec(phoneMiddleIdle, phoneMiddleIdle2),
                    bottom = spec(phoneBottomIdle, phoneBottomIdle2)
                )
            ),
            hostsCar = HostsFormat.at(hostsFormatCar, HostsFormat.INITIALS),
            hostsPhone = HostsFormat.at(hostsFormatPhone, HostsFormat.FULL),
            hostsCarStepMs = hostsRotateCarSeconds.coerceAtLeast(1) * 1000L,
            hostsPhoneStepMs = hostsRotatePhoneSeconds.coerceAtLeast(1) * 1000L
        )

    /** Background color of the clock drawn instead of cover art. */
    var clockBackground: Int
        get() = sp.getInt(KEY_CLOCK_BG, 0)
        set(v) = sp.edit { putInt(KEY_CLOCK_BG, v) }

    /** Color of the clock digits and hands; index 0 means automatic selection. */
    var clockForeground: Int
        get() = sp.getInt(KEY_CLOCK_FG, 0)
        set(v) = sp.edit { putInt(KEY_CLOCK_FG, v) }

    /**
     * Whether to append the year to the album in the "artist/title · album"
     * lines, when the catalog knows it. The album itself always shows when
     * available - this only controls the year suffix.
     */
    var enrichWithYear: Boolean
        get() = sp.getBoolean(KEY_ENRICH_ALBUM, true)
        set(v) = sp.edit { putBoolean(KEY_ENRICH_ALBUM, v) }

    /** Buffer profile index, see [BufferProfile.ALL]. */
    var bufferProfile: Int
        get() = sp.getInt(KEY_BUFFER, 1)
        set(v) = sp.edit { putInt(KEY_BUFFER, v) }

    /**
     * How long every change of what's on air waits before it reaches the
     * screens, in seconds; 0 = at once. For all stations and every source -
     * the stream, a title API, Triton - see RadioService.publish.
     *
     * The user's call (03.11.2026, after a weekend of driving): a station's
     * API names the next song while the presenter is still talking, and no
     * prediction of ours gets that right every time. A plain delay does.
     *
     * It replaced the hold on RNS's title API ("api_hold_seconds", 3 s by
     * the user's pick of 30.10.2026), which held each title for itself and
     * would only have added to this one. The stored key is simply no longer
     * read.
     */
    var metaDelaySeconds: Int
        get() = sp.getInt(KEY_META_DELAY, 0)
        set(v) = sp.edit { putInt(KEY_META_DELAY, v) }

    /**
     * What the end of a track is predicted from - an ordinal of
     * [TrackEnd]; see RadioService.scheduleStaleCheck.
     */
    var trackEnd: Int
        get() = sp.getInt(KEY_TRACK_END, TrackEnd.CATALOG_OR_GUESS.ordinal)
        set(v) = sp.edit { putInt(KEY_TRACK_END, v) }

    /**
     * How long a track is taken to run when its length is not known, in
     * minutes. Five was the fixed figure until 03.11.2026: generous, because
     * taking a correct description off the screen is worse than leaving a
     * finished one up a while longer.
     */
    var trackGuessMinutes: Int
        get() = sp.getInt(KEY_TRACK_GUESS, 5)
        set(v) = sp.edit { putInt(KEY_TRACK_GUESS, v) }

    /**
     * Margin on top of the predicted end, in seconds. Thirty was the fixed
     * figure until 03.11.2026: stations cut tracks short and talk over
     * endings, and over two hours of measured listening the next thing was
     * announced before the nominal end 15 times of 16 (FINDINGS.md, sec. 7).
     */
    var trackEndMarginSeconds: Int
        get() = sp.getInt(KEY_TRACK_MARGIN, 30)
        set(v) = sp.edit { putInt(KEY_TRACK_MARGIN, v) }

    /**
     * For how many minutes after the full hour a gap between tracks counts as
     * the news, so the programme gives way to the station - see
     * [net.mspanc.twinsenradio.playback.OnAirGuide]. 0 turns it off.
     *
     * The programme guide does not list the news and the title API says the
     * same slogan for it as for any talk, so the hour is the only clue there
     * is. A guess to be checked against the trace, which is why it is a setting.
     */
    var newsMinutes: Int
        get() = sp.getInt(KEY_NEWS_MINUTES, 5)
        set(v) = sp.edit { putInt(KEY_NEWS_MINUTES, v) }

    /** How cover art is delivered to Android Auto, see [ArtworkMode]. */
    var artworkMode: Int
        get() = sp.getInt(KEY_ARTWORK, ArtworkMode.RESOURCE_URI)
        set(v) = sp.edit { putInt(KEY_ARTWORK, v) }

    var userM3uUrls: List<String>
        get() = sp.getString(KEY_M3U, "").orEmpty()
            .lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
        set(v) = sp.edit { putString(KEY_M3U, v.joinToString("\n")) }

    init {
        // A single source of truth for all screens, seeded on first use
        synchronized(FAV_LOCK) {
            if (!favouritesSeeded) {
                _favourites.value = sp.getStringSet(KEY_FAV, emptySet()).orEmpty()
                favouritesSeeded = true
            }
        }
        synchronized(DISCOVERED_LOCK) {
            if (!discoveredSeeded) {
                _discovered.value = readDiscovered()
                discoveredSeeded = true
            }
        }
        synchronized(HIDDEN_LOCK) {
            if (!hiddenSeeded) {
                _hidden.value = sp.getStringSet(KEY_HIDDEN, emptySet()).orEmpty()
                hiddenSeeded = true
            }
        }
    }

    var favourites: Set<String>
        get() = _favourites.value
        set(v) {
            sp.edit { putStringSet(KEY_FAV, v) }
            _favourites.value = v
        }

    /** @return true if the station was added to favourites, false if it was removed. */
    fun toggleFavourite(stationId: String): Boolean {
        val cur = favourites.toMutableSet()
        val added = if (cur.contains(stationId)) {
            cur.remove(stationId)
            false
        } else {
            cur.add(stationId)
            true
        }
        favourites = cur
        return added
    }

    /**
     * Stations added manually from the online directory. We keep the full
     * data, not just the identifier: the directory can stop responding or
     * delete an entry, and a station once added should keep working in the
     * car even without access to the directory.
     */
    val discovered: List<Station> get() = _discovered.value

    fun addDiscovered(station: Station) {
        if (discovered.any { it.id == station.id }) return
        saveDiscovered(discovered + station)
    }

    fun removeDiscovered(stationId: String) {
        saveDiscovered(discovered.filterNot { it.id == stationId })
    }

    fun isDiscovered(stationId: String): Boolean = discovered.any { it.id == stationId }

    private fun saveDiscovered(list: List<Station>) {
        val arr = JSONArray()
        list.forEach { s ->
            val variants = JSONArray()
            s.streams.forEach { v ->
                variants.put(
                    JSONObject().put("url", v.url).put("label", v.label).put("kbps", v.kbps)
                )
            }
            arr.put(
                JSONObject()
                    .put("id", s.id)
                    // "name" always stays what the catalog said. Shortening
                    // happens on the way out, in readDiscovered, so a rule we
                    // improve later re-applies to stations added long ago -
                    // and a bad shortening can never eat the original.
                    .put("name", s.catalogName ?: s.name)
                    // Only a name the user typed goes in here. Absent means
                    // "whatever the rule makes of it".
                    .put("nazwaWlasna", if (s.renamed) s.name else "")
                    .put("genre", s.genre)
                    .put("stream", s.stream)
                    .put("streams", variants)
                    .put("logoUrl", s.logoUrl ?: "")
                    .put("country", s.country ?: "")
            )
        }
        sp.edit { putString(KEY_DISCOVERED, arr.toString()) }
        // Read back rather than publishing `list`: what everyone else sees must
        // be what a fresh start would give them, shortened names and all.
        // Publishing the raw list left a station called one thing until the
        // next launch and another thing afterwards.
        _discovered.value = readDiscovered()
    }

    /**
     * Gives a catalog station a name of the user's own, or - with a blank
     * [name] - hands it back to [StationNames]. The catalog's own wording is
     * never overwritten, so this is always reversible.
     */
    private fun renameDiscovered(stationId: String, name: String) {
        val wanted = name.trim()
        saveDiscovered(
            discovered.map { s ->
                if (s.id != stationId) {
                    s
                } else {
                    val catalog = s.catalogName ?: s.name
                    if (wanted.isEmpty()) {
                        s.copy(name = catalog, catalogName = null, renamed = false)
                    } else {
                        s.copy(name = wanted, catalogName = catalog, renamed = true)
                    }
                }
            }
        )
    }

    /**
     * Names the user gave to stations that are not from the catalog - built-in
     * ones and those from M3U lists. A catalog station keeps its own name inside
     * its record (see [saveDiscovered]), next to the catalog's wording; these
     * have no record of ours to keep it in, so they get a map by id.
     *
     * An M3U station's id is its position in the list, so a name follows the
     * position - the same as a chosen stream or a custom address does.
     */
    val ownNames: Map<String, String>
        get() = runCatching {
            val o = JSONObject(sp.getString(KEY_OWN_NAMES, null) ?: return emptyMap())
            o.keys().asSequence()
                .associateWith { o.optString(it) }
                .filterValues { it.isNotBlank() }
        }.getOrElse { emptyMap() }

    /**
     * Renames any station, or with a blank [name] gives it back the name its
     * source gave it. The original is never overwritten, so this is always
     * reversible.
     *
     * Announced on [renamedFlow] afterwards: the car must hear about it, and the
     * name is in more places than the list of catalog stations covers - the
     * favourites, the recent ones, and the line on the dashboard right now.
     */
    fun renameStation(station: Station, name: String) {
        val wanted = name.trim()
        if (station.source == Station.Source.DISCOVERED) {
            renameDiscovered(station.id, wanted)
        } else {
            val original = station.onAirName
            val names = ownNames.toMutableMap()
            // Typing the original back is the same as clearing the field - it
            // shouldn't leave a "renamed" station that looks untouched.
            if (wanted.isEmpty() || wanted == original) names.remove(station.id) else names[station.id] = wanted
            sp.edit { putString(KEY_OWN_NAMES, JSONObject(names as Map<*, *>).toString()) }
        }
        _renamed.tryEmit(station.id)
    }

    private fun readDiscovered(): List<Station> = runCatching {
        val raw = sp.getString(KEY_DISCOVERED, null) ?: return emptyList()
        val arr = JSONArray(raw)
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val variants = o.optJSONArray("streams")?.let { list ->
                (0 until list.length()).map { j ->
                    val v = list.getJSONObject(j)
                    StreamVariant(
                        url = v.getString("url"),
                        label = v.optString("label").ifBlank { Station.DEFAULT_LABEL },
                        kbps = v.optInt("kbps", 0)
                    )
                }
            }.orEmpty()
            val catalog = o.getString("name")
            val own = o.optString("nazwaWlasna").ifBlank { null }
            val display = own ?: StationNames.shorten(catalog)
            Station(
                id = o.getString("id"),
                name = display,
                genre = o.optString("genre", "Z sieci"),
                stream = o.getString("stream"),
                streams = variants,
                logoUrl = o.optString("logoUrl").ifBlank { null },
                source = Station.Source.DISCOVERED,
                catalogName = catalog.takeIf { it != display },
                renamed = own != null,
                country = o.optString("country").ifBlank { null }
            )
        }
    }.getOrElse { emptyList() }

    /**
     * Search history - separate for the local list and for the online
     * directory, because they're two different worlds: here you search for
     * "rmf", there for "jazz radio paris". Newest first, no duplicates.
     */
    var localSearchHistory: List<String>
        get() = readHistory(KEY_HISTORY_LOCAL)
        set(v) = writeHistory(KEY_HISTORY_LOCAL, v)

    var webSearchHistory: List<String>
        get() = readHistory(KEY_HISTORY_WEB)
        set(v) = writeHistory(KEY_HISTORY_WEB, v)

    fun pushLocalSearch(query: String) = pushHistory(KEY_HISTORY_LOCAL, query)

    fun pushWebSearch(query: String) = pushHistory(KEY_HISTORY_WEB, query)

    private fun pushHistory(key: String, query: String) {
        val q = query.trim()
        if (q.length < 2) return
        val current = readHistory(key).filterNot { it.equals(q, ignoreCase = true) }
        writeHistory(key, listOf(q) + current)
    }

    private fun readHistory(key: String): List<String> =
        sp.getString(key, "").orEmpty().lines().filter { it.isNotBlank() }

    private fun writeHistory(key: String, values: List<String>) =
        sp.edit { putString(key, values.take(HISTORY_LIMIT).joinToString("\n")) }

    /**
     * Built-in stations that the user has removed from the list.
     *
     * Built-in stations can't actually be deleted - they live in assets - so
     * instead we keep a set of hidden ones and skip them when building the
     * list. That makes removal reversible, and the list file stays untouched.
     */
    val hidden: Set<String> get() = _hidden.value

    fun hide(stationId: String) {
        saveHidden(hidden + stationId)
    }

    fun unhide(stationId: String) {
        saveHidden(hidden - stationId)
    }

    fun restoreAllHidden() = saveHidden(emptySet())

    fun isHidden(stationId: String) = stationId in hidden

    private fun saveHidden(value: Set<String>) {
        sp.edit { putStringSet(KEY_HIDDEN, value) }
        _hidden.value = value
    }

    /**
     * The chosen stream variant for a station. No entry = we take the best one
     * the station offers. We store the address, not the position index - the
     * variant list can change when the app is updated.
     */
    fun selectedStream(stationId: String): String? =
        sp.getString(KEY_STREAM_PREFIX + stationId, null)

    fun setSelectedStream(stationId: String, url: String?) = sp.edit {
        if (url == null) remove(KEY_STREAM_PREFIX + stationId) else putString(KEY_STREAM_PREFIX + stationId, url)
    }

    /**
     * A manually entered address. Takes priority over everything - even for
     * built-in stations, whose list file can't be edited.
     */
    fun customStream(stationId: String): String? =
        sp.getString(KEY_CUSTOM_STREAM_PREFIX + stationId, null)?.takeIf { it.isNotBlank() }

    fun setCustomStream(stationId: String, url: String?) = sp.edit {
        if (url.isNullOrBlank()) {
            remove(KEY_CUSTOM_STREAM_PREFIX + stationId)
        } else {
            putString(KEY_CUSTOM_STREAM_PREFIX + stationId, url.trim())
        }
    }

    /** Custom logo uploaded by the user - a path to a file in the app's directory. */
    /**
     * The last slogan a station sent about itself ("Pion i poziom!"), for the
     * screen before play - like the station's own app, which shows it there.
     * Written only when it changes: it comes again with every block.
     */
    fun slogan(stationId: String): String? = sp.getString(KEY_SLOGAN_PREFIX + stationId, null)

    fun rememberSlogan(stationId: String, slogan: String) {
        if (slogan(stationId) != slogan) sp.edit { putString(KEY_SLOGAN_PREFIX + stationId, slogan) }
    }

    fun customLogo(stationId: String): String? =
        sp.getString(KEY_CUSTOM_LOGO_PREFIX + stationId, null)?.takeIf { it.isNotBlank() }

    fun setCustomLogo(stationId: String, path: String?) = sp.edit {
        if (path.isNullOrBlank()) {
            remove(KEY_CUSTOM_LOGO_PREFIX + stationId)
        } else {
            putString(KEY_CUSTOM_LOGO_PREFIX + stationId, path)
        }
    }

    /**
     * How many times the station has been turned on. Used to sort by "most
     * frequently listened to" - after a few weeks of driving this is the best
     * ordering we can offer.
     */
    fun playCount(stationId: String): Int = sp.getInt(KEY_PLAYS_PREFIX + stationId, 0)

    fun bumpPlayCount(stationId: String) =
        sp.edit { putInt(KEY_PLAYS_PREFIX + stationId, playCount(stationId) + 1) }

    /** Station list order, see [StationSort]. */
    var stationSort: StationSort
        get() = StationSort.at(sp.getInt(KEY_SORT_STATIONS, 0))
        set(v) = sp.edit { putInt(KEY_SORT_STATIONS, v.ordinal) }

    /** Search results order in the directory, see [DiscoverSort]. */
    var discoverSort: DiscoverSort
        get() = DiscoverSort.at(sp.getInt(KEY_SORT_DISCOVER, 0))
        set(v) = sp.edit { putInt(KEY_SORT_DISCOVER, v.ordinal) }

    /** Recently listened to, newest first. */
    var recent: List<String>
        get() = sp.getString(KEY_RECENT, "").orEmpty().lines().filter { it.isNotBlank() }
        set(v) = sp.edit { putString(KEY_RECENT, v.take(20).joinToString("\n")) }

    fun pushRecent(stationId: String) {
        recent = listOf(stationId) + recent.filter { it != stationId }
    }

    fun registerListener(l: SharedPreferences.OnSharedPreferenceChangeListener) =
        sp.registerOnSharedPreferenceChangeListener(l)

    fun unregisterListener(l: SharedPreferences.OnSharedPreferenceChangeListener) =
        sp.unregisterOnSharedPreferenceChangeListener(l)

    companion object {
        /**
         * Favourites as a stream, rather than polling preferences on demand.
         *
         * Previously each screen read them at its own moment - the list when
         * coming to the foreground, the playback screen when rendering,
         * Android Auto when building buttons - and the states would drift
         * apart from each other. Now there's a single source of truth that
         * announces changes, and everyone interested observes it.
         */
        private val _favourites = MutableStateFlow<Set<String>>(emptySet())
        val favouritesFlow: StateFlow<Set<String>> = _favourites

        private var favouritesSeeded = false
        private val FAV_LOCK = Any()

        /**
         * Stations pulled in from the directory - just like favourites, a
         * single source of truth with a change stream, so the list on the
         * phone and the tree in the car rebuild at the same moment.
         */
        private val _discovered = MutableStateFlow<List<Station>>(emptyList())
        val discoveredFlow: StateFlow<List<Station>> = _discovered

        private var discoveredSeeded = false
        private val DISCOVERED_LOCK = Any()

        /**
         * A station's name changed - its id. Events rather than state: nobody
         * needs the last rename, only to know one happened, and a StateFlow
         * would replay it to every new collector.
         */
        private val _renamed = MutableSharedFlow<String>(extraBufferCapacity = 8)
        val renamedFlow: SharedFlow<String> = _renamed

        /** Hidden built-in stations - observable just like favourites. */
        private val _hidden = MutableStateFlow<Set<String>>(emptySet())
        val hiddenFlow: StateFlow<Set<String>> = _hidden

        private var hiddenSeeded = false
        private val HIDDEN_LOCK = Any()

        const val KEY_DIAG = "diagnostic_mode"
        const val KEY_DIAG_API = "diagnostic_api_names"
        const val KEY_HOSTS_JOIN = "hosts_join"
        const val KEY_HOSTS_FORMAT_CAR = "hosts_format_car"
        const val KEY_HOSTS_FORMAT_PHONE = "hosts_format_phone"
        const val KEY_HOSTS_ROTATE_CAR = "hosts_rotate_car_seconds"
        const val KEY_HOSTS_ROTATE_PHONE = "hosts_rotate_phone_seconds"
        const val HOSTS_ROTATE_DEFAULT = 2

        /** What the settings offer for [hostsRotateCarSeconds] and [hostsRotatePhoneSeconds]. */
        val HOSTS_ROTATE_CHOICES = listOf(1, 2, 3, 4, 5, 6, 8, 10, 15, 20, 30)
        const val KEY_PHONE_TOP = "phone_line_top"
        const val KEY_PHONE_TOP_2 = "phone_line_top_2"
        const val KEY_PHONE_MIDDLE = "phone_line_middle"
        const val KEY_PHONE_MIDDLE_2 = "phone_line_middle_2"
        const val KEY_PHONE_BOTTOM = "phone_line_bottom"
        const val KEY_PHONE_BOTTOM_2 = "phone_line_bottom_2"
        const val KEY_PHONE_TOP_IDLE = "phone_line_top_idle"
        const val KEY_PHONE_TOP_IDLE_2 = "phone_line_top_idle_2"
        const val KEY_PHONE_MIDDLE_IDLE = "phone_line_middle_idle"
        const val KEY_PHONE_MIDDLE_IDLE_2 = "phone_line_middle_idle_2"
        const val KEY_PHONE_BOTTOM_IDLE = "phone_line_bottom_idle"
        const val KEY_PHONE_BOTTOM_IDLE_2 = "phone_line_bottom_idle_2"

        /** Every key of the phone's own lines - none of them concerns the car. */
        val PHONE_LINE_KEYS = setOf(
            KEY_PHONE_TOP, KEY_PHONE_TOP_2, KEY_PHONE_MIDDLE, KEY_PHONE_MIDDLE_2, KEY_PHONE_BOTTOM, KEY_PHONE_BOTTOM_2, KEY_PHONE_TOP_IDLE, KEY_PHONE_TOP_IDLE_2, KEY_PHONE_MIDDLE_IDLE, KEY_PHONE_MIDDLE_IDLE_2, KEY_PHONE_BOTTOM_IDLE, KEY_PHONE_BOTTOM_IDLE_2
        )
        const val KEY_TRACE = "trace_enabled"
        const val KEY_STRIP_ICY = "strip_icy_in_diagnostic"
        const val KEY_LINE_TOP = "line_top"
        const val KEY_LINE_MIDDLE = "line_middle"
        const val KEY_LINE_BOTTOM = "line_bottom"
        const val KEY_LINE_TOP_IDLE = "line_top_idle"
        const val KEY_LINE_MIDDLE_IDLE = "line_middle_idle"
        const val KEY_LINE_BOTTOM_IDLE = "line_bottom_idle"
        const val KEY_LINE_TOP_2 = "line_top_2"
        const val KEY_LINE_MIDDLE_2 = "line_middle_2"
        const val KEY_LINE_BOTTOM_2 = "line_bottom_2"
        const val KEY_LINE_TOP_IDLE_2 = "line_top_idle_2"
        const val KEY_LINE_MIDDLE_IDLE_2 = "line_middle_idle_2"
        const val KEY_LINE_BOTTOM_IDLE_2 = "line_bottom_idle_2"
        const val KEY_CLOCK_FACE = "clock_face"
        const val KEY_CLOCK_ALWAYS = "clock_cover_always"
        const val KEY_ART_PLAYING = "art_playing"
        const val KEY_ART_IDLE = "art_idle"
        const val KEY_CLOCK_BG = "clock_background"
        const val KEY_CLOCK_FG = "clock_foreground"
        const val KEY_ENRICH_ALBUM = "enrich_with_album"
        const val KEY_SWAP = "swap_title_artist"
        const val KEY_STYLE_BROWSABLE = "aa_style_browsable"
        const val KEY_STYLE_PLAYABLE = "aa_style_playable"
        const val KEY_BUFFER = "buffer_profile"
        const val KEY_META_DELAY = "meta_delay_seconds"

        /** What the settings offer for [metaDelaySeconds]. */
        val META_DELAY_CHOICES = listOf(0, 2, 3, 5, 8, 10, 15, 20, 30, 45, 60)

        const val KEY_TRACK_END = "track_end"
        const val KEY_TRACK_GUESS = "track_guess_minutes"
        const val KEY_TRACK_MARGIN = "track_end_margin_seconds"

        /** What the settings offer for [trackGuessMinutes]. */
        val TRACK_GUESS_CHOICES = listOf(3, 4, 5, 6, 8, 10, 15)

        /** What the settings offer for [trackEndMarginSeconds]. */
        val TRACK_MARGIN_CHOICES = listOf(0, 10, 20, 30, 45, 60, 90, 120)
        const val KEY_NEWS_MINUTES = "news_minutes"

        /** What the settings offer for [newsMinutes]. */
        val NEWS_MINUTES_CHOICES = listOf(0, 3, 5, 8, 10, 15)
        const val KEY_ARTWORK = "artwork_mode"
        const val KEY_M3U = "user_m3u"
        const val KEY_FAV = "favourites"
        const val KEY_RECENT = "recent"
        const val KEY_DISCOVERED = "discovered_stations"
        const val KEY_HIDDEN = "hidden_stations"
        const val KEY_OWN_NAMES = "own_station_names"
        const val KEY_SORT_STATIONS = "sort_stations"
        const val KEY_SORT_DISCOVER = "sort_discover"

        // Station-dependent keys - the full key is the prefix plus its identifier
        private const val KEY_STREAM_PREFIX = "stream_choice_"
        private const val KEY_CUSTOM_STREAM_PREFIX = "stream_custom_"
        private const val KEY_CUSTOM_LOGO_PREFIX = "logo_custom_"
        private const val KEY_SLOGAN_PREFIX = "slogan_"
        private const val KEY_PLAYS_PREFIX = "plays_"
        const val KEY_HISTORY_LOCAL = "search_history_local"
        const val KEY_HISTORY_WEB = "search_history_web"

        /** This many entries is enough - a longer list wouldn't fit on screen anyway. */
        private const val HISTORY_LIMIT = 10
    }
}

/**
 * The four presentation schemes that Android Auto actually exposes to media
 * apps (the CONTENT_STYLE_* keys in the MediaBrowser extensions).
 */
object ContentStyle {
    const val LIST = 1
    const val GRID = 2
    const val CATEGORY_LIST = 3
    const val CATEGORY_GRID = 4

    const val EXTRA_SUPPORTED = "android.media.browse.CONTENT_STYLE_SUPPORTED"
    const val EXTRA_BROWSABLE_HINT = "android.media.browse.CONTENT_STYLE_BROWSABLE_HINT"
    const val EXTRA_PLAYABLE_HINT = "android.media.browse.CONTENT_STYLE_PLAYABLE_HINT"

    val LABELS = listOf(
        "Lista (LIST)",
        "Siatka (GRID)",
        "Lista kategorii (CATEGORY_LIST)",
        "Siatka kategorii (CATEGORY_GRID)"
    )

    fun indexToValue(i: Int) = i + 1
    fun valueToIndex(v: Int) = (v - 1).coerceIn(0, 3)
}

object ArtworkMode {
    /** android.resource:// - Android Auto fetches the logo directly from APK resources. */
    const val RESOURCE_URI = 0
    /** PNG bytes in the artworkData field - works even when the HU can't handle URIs. */
    const val EMBEDDED_BYTES = 1
    /** No cover art - for checking what the AID shows without graphics. */
    const val NONE = 2

    val LABELS = listOf(
        "URI zasobu (android.resource://)",
        "Bajty w metadanych (artworkData)",
        "Bez okładki"
    )
}

/** Buffering profiles. Values in ms. */
data class BufferProfile(
    val label: String,
    val minBufferMs: Int,
    val maxBufferMs: Int,
    val forPlaybackMs: Int,
    val afterRebufferMs: Int
) {
    companion object {
        val ALL = listOf(
            BufferProfile("Mały — start ~1 s, zapas 20 s", 20_000, 30_000, 1_000, 3_000),
            BufferProfile("Średni — start ~2 s, zapas 45 s (domyślny)", 45_000, 75_000, 2_000, 6_000),
            BufferProfile("Duży — start ~4 s, zapas 120 s", 120_000, 180_000, 4_000, 12_000)
        )

        fun at(index: Int) = ALL.getOrElse(index) { ALL[1] }
    }
}
