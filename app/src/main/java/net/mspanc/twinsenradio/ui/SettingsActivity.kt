package net.mspanc.twinsenradio.ui

import android.os.Bundle
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Filter
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.textfield.MaterialAutoCompleteTextView
import kotlinx.coroutines.launch
import net.mspanc.twinsenradio.R
import net.mspanc.twinsenradio.data.ArtContent
import net.mspanc.twinsenradio.data.HostsFormat
import net.mspanc.twinsenradio.data.HostsJoin
import net.mspanc.twinsenradio.data.PhoneLine
import net.mspanc.twinsenradio.data.TrackEnd
import net.mspanc.twinsenradio.data.ArtworkMode
import net.mspanc.twinsenradio.data.BufferProfile
import net.mspanc.twinsenradio.data.ClockColors
import net.mspanc.twinsenradio.data.ContentStyle
import net.mspanc.twinsenradio.data.Line
import net.mspanc.twinsenradio.data.LineContent
import net.mspanc.twinsenradio.data.Prefs
import net.mspanc.twinsenradio.data.StationRepository
import net.mspanc.twinsenradio.databinding.ActivitySettingsBinding
import net.mspanc.twinsenradio.playback.DiagnosticFields
import net.mspanc.twinsenradio.playback.Trace

class SettingsActivity : AppCompatActivity() {

    private lateinit var b: ActivitySettingsBinding
    private lateinit var prefs: Prefs

    /** The selected index of each list - MaterialAutoCompleteTextView holds text, not a position. */
    private val chosen = HashMap<Int, Int>()

    /** Which LineContent values each line dropdown offers - see [bindChoices]. */
    private val lineChoices = HashMap<Int, List<LineContent>>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(b.root)
        prefs = Prefs(this)

        b.toolbar.setNavigationOnClickListener { finish() }

        // --- dashboard display -------------------------------------------------
        // Labels and hints come from the Line enum, so the row descriptions
        // aren't duplicated in two places.
        b.swEnrich.isChecked = prefs.enrichWithYear
        bindPair(b.lblLineTop, b.noteLineTop, b.ddLineTop, b.ddLineTop2, Line.TOP, LineContent.WHEN_PLAYING, prefs.lineTop, prefs.lineTop2)
        bindPair(b.lblLineMiddle, b.noteLineMiddle, b.ddLineMiddle, b.ddLineMiddle2, Line.MIDDLE, LineContent.WHEN_PLAYING, prefs.lineMiddle, prefs.lineMiddle2)
        bindPair(b.lblLineBottom, b.noteLineBottom, b.ddLineBottom, b.ddLineBottom2, Line.BOTTOM, LineContent.WHEN_PLAYING, prefs.lineBottom, prefs.lineBottom2)
        bindPair(b.lblLineTopIdle, b.noteLineTopIdle, b.ddLineTopIdle, b.ddLineTopIdle2, Line.TOP, LineContent.WHEN_IDLE, prefs.lineTopIdle, prefs.lineTopIdle2)
        bindPair(b.lblLineMiddleIdle, b.noteLineMiddleIdle, b.ddLineMiddleIdle, b.ddLineMiddleIdle2, Line.MIDDLE, LineContent.WHEN_IDLE, prefs.lineMiddleIdle, prefs.lineMiddleIdle2)
        bindPair(b.lblLineBottomIdle, b.noteLineBottomIdle, b.ddLineBottomIdle, b.ddLineBottomIdle2, Line.BOTTOM, LineContent.WHEN_IDLE, prefs.lineBottomIdle, prefs.lineBottomIdle2)
        bind(b.ddHostsCar, HostsFormat.LABELS, HostsFormat.at(prefs.hostsFormatCar, HostsFormat.INITIALS).ordinal) {
            updateHostsRotateEnabled()
        }
        bind(b.ddHostsRotateCar, Prefs.HOSTS_ROTATE_CHOICES.map { "$it s" }, rotateIndex(prefs.hostsRotateCarSeconds))

        // --- the phone's playback screen -------------------------------------
        // Its own three lines, from the same entries - see PhoneLayout.
        bindPair(b.lblPhoneTop, b.notePhoneTop, b.ddPhoneTop, b.ddPhoneTop2, PhoneLine.TOP.label, PhoneLine.TOP.hint, LineContent.WHEN_PLAYING, prefs.phoneTop, prefs.phoneTop2)
        bindPair(b.lblPhoneMiddle, b.notePhoneMiddle, b.ddPhoneMiddle, b.ddPhoneMiddle2, PhoneLine.MIDDLE.label, PhoneLine.MIDDLE.hint, LineContent.WHEN_PLAYING, prefs.phoneMiddle, prefs.phoneMiddle2)
        bindPair(b.lblPhoneBottom, b.notePhoneBottom, b.ddPhoneBottom, b.ddPhoneBottom2, PhoneLine.BOTTOM.label, PhoneLine.BOTTOM.hint, LineContent.WHEN_PLAYING, prefs.phoneBottom, prefs.phoneBottom2)
        bindPair(b.lblPhoneTopIdle, b.notePhoneTopIdle, b.ddPhoneTopIdle, b.ddPhoneTopIdle2, PhoneLine.TOP.label, PhoneLine.TOP.hint, LineContent.WHEN_IDLE, prefs.phoneTopIdle, prefs.phoneTopIdle2)
        bindPair(b.lblPhoneMiddleIdle, b.notePhoneMiddleIdle, b.ddPhoneMiddleIdle, b.ddPhoneMiddleIdle2, PhoneLine.MIDDLE.label, PhoneLine.MIDDLE.hint, LineContent.WHEN_IDLE, prefs.phoneMiddleIdle, prefs.phoneMiddleIdle2)
        bindPair(b.lblPhoneBottomIdle, b.notePhoneBottomIdle, b.ddPhoneBottomIdle, b.ddPhoneBottomIdle2, PhoneLine.BOTTOM.label, PhoneLine.BOTTOM.hint, LineContent.WHEN_IDLE, prefs.phoneBottomIdle, prefs.phoneBottomIdle2)
        bind(b.ddHostsPhone, HostsFormat.LABELS, HostsFormat.at(prefs.hostsFormatPhone, HostsFormat.FULL).ordinal) {
            updateHostsRotateEnabled()
        }
        bind(b.ddHostsRotatePhone, Prefs.HOSTS_ROTATE_CHOICES.map { "$it s" }, rotateIndex(prefs.hostsRotatePhoneSeconds))
        updateHostsRotateEnabled()
        // The "· album" options' labels spell out whether they'll carry a year -
        // keep that in sync with the switch without losing what's already picked.
        b.swEnrich.setOnCheckedChangeListener { _, checked ->
            (carLineDropdowns() + phoneLineDropdowns()).forEach { bind(it, LineContent.labels(lineChoices[it.id].orEmpty(), checked), pick(it)) }
        }

        // --- artwork -------------------------------------------------------
        // One choice per state, exactly like the lines above it.
        bind(b.ddArtPlaying, ArtContent.LABELS, artPosition(prefs.artPlaying)) { updateClockOptionsEnabled() }
        bind(b.ddArtIdle, ArtContent.LABELS, artPosition(prefs.artIdle)) { updateClockOptionsEnabled() }
        bind(b.ddClockBg, ClockColors.BACKGROUND_LABELS, prefs.clockBackground)
        bind(b.ddClockFg, ClockColors.FOREGROUND_LABELS, prefs.clockForeground)
        bind(b.ddArtwork, ArtworkMode.LABELS, prefs.artworkMode)
        updateClockOptionsEnabled()

        // --- diagnostics -----------------------------------------------------
        b.swDiag.isChecked = prefs.diagnosticMode
        b.swDiagApi.isChecked = prefs.diagnosticShowApiName
        b.swDiagApi.setOnCheckedChangeListener { _, _ -> renderLegend() }
        bind(b.ddHostsJoin, HostsJoin.LABELS, HostsJoin.at(prefs.hostsJoin).ordinal)
        renderLegend()

        b.swTrace.isChecked = prefs.traceEnabled
        b.btnTraceClear.setOnClickListener {
            Trace.clear(this)
            // The delete runs on the trace's own thread, so a size read this
            // instant would still be the old one.
            b.tvTraceState.postDelayed({ renderTrace() }, 300)
            Toast.makeText(this, R.string.opt_trace_cleared, Toast.LENGTH_SHORT).show()
        }
        renderTrace()

        // --- the rest ----------------------------------------------------------
        bind(b.ddBrowsable, ContentStyle.LABELS, ContentStyle.valueToIndex(prefs.browsableStyle))
        bind(b.ddPlayable, ContentStyle.LABELS, ContentStyle.valueToIndex(prefs.playableStyle))
        bind(b.ddBuffer, BufferProfile.ALL.map { it.label }, prefs.bufferProfile)
        // Both are stored as the value itself, not a position, so the list of
        // choices can change without moving anybody's setting.
        bind(b.ddTrackEnd, TrackEnd.LABELS, TrackEnd.at(prefs.trackEnd).ordinal) { updateTrackEndOptionsEnabled() }
        bind(
            b.ddTrackGuess,
            Prefs.TRACK_GUESS_CHOICES.map { "$it min" },
            Prefs.TRACK_GUESS_CHOICES.indexOf(prefs.trackGuessMinutes).coerceAtLeast(0)
        )
        bind(
            b.ddTrackMargin,
            Prefs.TRACK_MARGIN_CHOICES.map { if (it == 0) "Bez zapasu" else "$it s" },
            Prefs.TRACK_MARGIN_CHOICES.indexOf(prefs.trackEndMarginSeconds).coerceAtLeast(0)
        )
        updateTrackEndOptionsEnabled()
        bind(
            b.ddMetaDelay,
            Prefs.META_DELAY_CHOICES.map { if (it == 0) "Bez opóźnienia" else "$it s" },
            Prefs.META_DELAY_CHOICES.indexOf(prefs.metaDelaySeconds).coerceAtLeast(0)
        )
        bind(
            b.ddNewsMinutes,
            Prefs.NEWS_MINUTES_CHOICES.map { if (it == 0) "Nie rozpoznawaj serwisu" else "$it min" },
            Prefs.NEWS_MINUTES_CHOICES.indexOf(prefs.newsMinutes).coerceAtLeast(0)
        )
        b.etM3u.setText(prefs.userM3uUrls.joinToString("\n"))
        renderHidden()

        b.btnSave.setOnClickListener { save() }
    }

    /**
     * Binds a dropdown list. Material holds text in it, but we need the
     * index - hence our own map of selected positions.
     */
    private fun bind(
        dropdown: MaterialAutoCompleteTextView,
        labels: List<String>,
        selected: Int,
        onPick: (Int) -> Unit = {}
    ) {
        val index = selected.coerceIn(labels.indices)
        // Recreating the screen - which the car's connection does - restores
        // the field's text, and restored text runs the list through its filter.
        // What was left was one entry at position 0, and that position was then
        // saved as the first entry of the full list (seen in the car, 04.11.2026:
        // no choice in the list, and a line quietly set to "Tytul utworu"). Our
        // own state is kept by [onSaveInstanceState]; the view must not keep any.
        dropdown.isSaveEnabled = false
        dropdown.setAdapter(UnfilteredAdapter(labels))
        dropdown.setText(labels[index], false)
        chosen[dropdown.id] = index
        dropdown.setOnItemClickListener { _, _, position, _ ->
            chosen[dropdown.id] = position
            onPick(position)
        }
    }

    /** Fills one line dropdown, translating between the stored ordinal and a position. */
    private fun bindChoices(
        dropdown: MaterialAutoCompleteTextView,
        choices: List<LineContent>,
        selected: Int,
        fallback: LineContent = choices.firstOrNull() ?: LineContent.EMPTY
    ) {
        lineChoices[dropdown.id] = choices
        // A value this list doesn't offer - an old setting, or one saved by a
        // later version - lands on [fallback] rather than on whatever happens
        // to sit at that index.
        val position = choices.indexOf(LineContent.at(selected))
            .takeIf { it >= 0 }
            ?: choices.indexOf(fallback).coerceAtLeast(0)
        bind(dropdown, LineContent.labels(choices, b.swEnrich.isChecked), position)
    }

    /**
     * Binds one line: what it carries, and what it carries after the dot.
     *
     * Both lists offer everything (user's call, 04.11.2026). The second one
     * used to hide what the first was showing, which took entries away from a
     * list promised to be complete. Picking the same thing twice is harmless:
     * [net.mspanc.twinsenradio.playback.MetadataFactory] shows it once.
     */
    private fun bindPair(
        title: TextView,
        note: TextView,
        primary: MaterialAutoCompleteTextView,
        secondary: MaterialAutoCompleteTextView,
        line: Line,
        choices: List<LineContent>,
        selectedPrimary: Int,
        selectedSecondary: Int
    ) = bindPair(title, note, primary, secondary, line.label, line.hint, choices, selectedPrimary, selectedSecondary)

    /**
     * One line's frame: its name and what it is on the screen above the two
     * fields, so the pair reads as one line (the hint used to sit between them
     * and the two pairs ran into each other - user, 17.11.2026).
     */
    private fun bindPair(
        title: TextView,
        note: TextView,
        primary: MaterialAutoCompleteTextView,
        secondary: MaterialAutoCompleteTextView,
        label: String,
        hint: String,
        choices: List<LineContent>,
        selectedPrimary: Int,
        selectedSecondary: Int
    ) {
        title.text = label
        note.text = hint
        note.visibility = if (hint.isBlank()) View.GONE else View.VISIBLE
        // A retired composite is unfolded here exactly as it is when the
        // service reads it, so the screen shows what the car shows. Without
        // this the picker would fail to find it, quietly fall back to the first
        // entry, and the next save would write that instead.
        val spec = LineContent.expandedBy(
            LineContent.at(selectedPrimary),
            LineContent.at(selectedSecondary)
        )
        bindChoices(primary, choices, spec.primary.ordinal)
        bindChoices(secondary, choices, spec.secondary.ordinal, LineContent.EMPTY)
    }

    private fun carLineDropdowns() = listOf(
        b.ddLineTop, b.ddLineMiddle, b.ddLineBottom, b.ddLineTop2, b.ddLineMiddle2, b.ddLineBottom2,
        b.ddLineTopIdle, b.ddLineMiddleIdle, b.ddLineBottomIdle,
        b.ddLineTopIdle2, b.ddLineMiddleIdle2, b.ddLineBottomIdle2
    )

    private fun phoneLineDropdowns() = listOf(
        b.ddPhoneTop, b.ddPhoneMiddle, b.ddPhoneBottom, b.ddPhoneTop2, b.ddPhoneMiddle2, b.ddPhoneBottom2,
        b.ddPhoneTopIdle, b.ddPhoneMiddleIdle, b.ddPhoneBottomIdle,
        b.ddPhoneTopIdle2, b.ddPhoneMiddleIdle2, b.ddPhoneBottomIdle2
    )

    /** A dropdown's list is a list of choices, not suggestions: it never narrows. */
    private inner class UnfilteredAdapter(private val labels: List<String>) :
        ArrayAdapter<String>(this@SettingsActivity, android.R.layout.simple_list_item_1, labels) {
        private val everything = object : Filter() {
            override fun performFiltering(constraint: CharSequence?) =
                FilterResults().apply {
                    values = labels
                    count = labels.size
                }

            override fun publishResults(constraint: CharSequence?, results: FilterResults?) =
                notifyDataSetChanged()

            override fun convertResultToString(resultValue: Any?) = resultValue as? String ?: ""
        }

        override fun getFilter(): Filter = everything
    }

    /**
     * The picks not saved yet survive the screen being recreated. The fields
     * don't keep their own text any more - see [bind] - so it is put back here,
     * from the position, and can't disagree with what a save would write.
     */
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        val ids = chosen.keys.toIntArray()
        outState.putIntArray(STATE_IDS, ids)
        outState.putIntArray(STATE_PICKS, IntArray(ids.size) { chosen.getValue(ids[it]) })
    }

    override fun onRestoreInstanceState(savedInstanceState: Bundle) {
        super.onRestoreInstanceState(savedInstanceState)
        val ids = savedInstanceState.getIntArray(STATE_IDS) ?: return
        val picks = savedInstanceState.getIntArray(STATE_PICKS) ?: return
        ids.zip(picks.asIterable()).forEach { (id, position) ->
            val dropdown = findViewById<MaterialAutoCompleteTextView>(id) ?: return@forEach
            val label = dropdown.adapter?.takeIf { position < it.count }?.getItem(position) as? String
                ?: return@forEach
            chosen[id] = position
            dropdown.setText(label, false)
        }
        updateClockOptionsEnabled()
        updateTrackEndOptionsEnabled()
    }

    /** Turns a dropdown's position back into the ordinal that gets stored. */
    private fun pickLine(dropdown: MaterialAutoCompleteTextView): Int {
        val choices = lineChoices[dropdown.id] ?: LineContent.WHEN_PLAYING
        return choices.getOrElse(pick(dropdown)) { choices.first() }.ordinal
    }

    private fun pick(dropdown: MaterialAutoCompleteTextView): Int = chosen[dropdown.id] ?: 0

    // The picture is stored as an ordinal, but the picker no longer offers every
    // entry ("Puste" is gone), so a position in the list is not an ordinal.
    private fun artPosition(stored: Int): Int = ArtContent.OFFERED.indexOf(ArtContent.at(stored)).coerceAtLeast(0)

    private fun pickArt(dropdown: MaterialAutoCompleteTextView): ArtContent =
        ArtContent.OFFERED.getOrElse(pick(dropdown)) { ArtContent.COVER }

    private fun rotateIndex(seconds: Int) = Prefs.HOSTS_ROTATE_CHOICES.indexOf(seconds)
        .takeIf { it >= 0 } ?: Prefs.HOSTS_ROTATE_CHOICES.indexOf(Prefs.HOSTS_ROTATE_DEFAULT)

    /** The time of a turn matters only when the presenters take turns. */
    private fun updateHostsRotateEnabled() {
        listOf(
            b.tilHostsRotateCar to (HostsFormat.at(pick(b.ddHostsCar)) == HostsFormat.ROTATE),
            b.tilHostsRotatePhone to (HostsFormat.at(pick(b.ddHostsPhone)) == HostsFormat.ROTATE)
        ).forEach { (til, on) ->
            til.isEnabled = on
            til.alpha = if (on) 1f else 0.4f
        }
    }

    /** The fixed time and the margin matter only to a mode that uses them. */
    private fun updateTrackEndOptionsEnabled() {
        val mode = TrackEnd.at(pick(b.ddTrackEnd))
        listOf(b.tilTrackGuess to mode.usesGuess, b.tilTrackMargin to (mode != TrackEnd.OFF)).forEach { (til, on) ->
            til.isEnabled = on
            til.alpha = if (on) 1f else 0.4f
        }
    }

    /** Clock colours matter only if at least one of the two states draws a clock. */
    private fun updateClockOptionsEnabled() {
        val usesClock = listOf(b.ddArtPlaying, b.ddArtIdle)
            .any { pickArt(it).clockFace != null }
        listOf(b.tilClockBg, b.tilClockFg).forEach {
            it.isEnabled = usesClock
            it.alpha = if (usesClock) 1f else 0.4f
        }
    }

    /**
     * Stations removed from the list. Built-in ones can't be deleted, so they're
     * only hidden - and this is the only place they can be recovered from.
     */
    private fun renderHidden() {
        val repo = StationRepository.get(this)
        val hidden = prefs.hidden
        if (hidden.isEmpty()) {
            b.hiddenBox.visibility = View.GONE
            return
        }
        val names = repo.allIncludingHidden()
            .filter { it.id in hidden }
            .joinToString(", ") { it.name }
        b.hiddenBox.visibility = View.VISIBLE
        b.hiddenLabel.text = getString(R.string.opt_hidden_label, names.ifBlank { "${hidden.size}" })
        b.btnRestoreHidden.setOnClickListener {
            prefs.restoreAllHidden()
            renderHidden()
            Toast.makeText(this, R.string.opt_restored_toast, Toast.LENGTH_SHORT).show()
        }
    }

    private fun renderLegend() {
        b.tvLegend.text = DiagnosticFields.legend(b.swDiagApi.isChecked)
    }

    /** How much of a drive is on the phone, and where it sits. */
    private fun renderTrace() {
        val (count, bytes) = Trace.size(this)
        b.tvTraceState.text = if (count == 0) {
            getString(R.string.opt_trace_empty)
        } else {
            val size = if (bytes < 1024 * 1024) {
                "${bytes / 1024} kB"
            } else {
                String.format(java.util.Locale.getDefault(), "%.1f MB", bytes / 1024.0 / 1024.0)
            }
            getString(R.string.opt_trace_state, count, size) + "\n" + Trace.dir(this).absolutePath
        }
    }

    private fun save() {
        prefs.lineTop = pickLine(b.ddLineTop)
        prefs.lineMiddle = pickLine(b.ddLineMiddle)
        prefs.lineBottom = pickLine(b.ddLineBottom)
        prefs.lineTopIdle = pickLine(b.ddLineTopIdle)
        prefs.lineMiddleIdle = pickLine(b.ddLineMiddleIdle)
        prefs.lineBottomIdle = pickLine(b.ddLineBottomIdle)
        prefs.lineTop2 = pickLine(b.ddLineTop2)
        prefs.lineMiddle2 = pickLine(b.ddLineMiddle2)
        prefs.lineBottom2 = pickLine(b.ddLineBottom2)
        prefs.lineTopIdle2 = pickLine(b.ddLineTopIdle2)
        prefs.lineMiddleIdle2 = pickLine(b.ddLineMiddleIdle2)
        prefs.lineBottomIdle2 = pickLine(b.ddLineBottomIdle2)
        prefs.hostsFormatCar = pick(b.ddHostsCar)
        prefs.hostsRotateCarSeconds = Prefs.HOSTS_ROTATE_CHOICES[pick(b.ddHostsRotateCar)]
        prefs.enrichWithYear = b.swEnrich.isChecked

        prefs.phoneTop = pickLine(b.ddPhoneTop)
        prefs.phoneTop2 = pickLine(b.ddPhoneTop2)
        prefs.phoneMiddle = pickLine(b.ddPhoneMiddle)
        prefs.phoneMiddle2 = pickLine(b.ddPhoneMiddle2)
        prefs.phoneBottom = pickLine(b.ddPhoneBottom)
        prefs.phoneBottom2 = pickLine(b.ddPhoneBottom2)
        prefs.phoneTopIdle = pickLine(b.ddPhoneTopIdle)
        prefs.phoneTopIdle2 = pickLine(b.ddPhoneTopIdle2)
        prefs.phoneMiddleIdle = pickLine(b.ddPhoneMiddleIdle)
        prefs.phoneMiddleIdle2 = pickLine(b.ddPhoneMiddleIdle2)
        prefs.phoneBottomIdle = pickLine(b.ddPhoneBottomIdle)
        prefs.phoneBottomIdle2 = pickLine(b.ddPhoneBottomIdle2)
        prefs.hostsFormatPhone = pick(b.ddHostsPhone)
        prefs.hostsRotatePhoneSeconds = Prefs.HOSTS_ROTATE_CHOICES[pick(b.ddHostsRotatePhone)]

        prefs.artPlaying = pickArt(b.ddArtPlaying).ordinal
        prefs.artIdle = pickArt(b.ddArtIdle).ordinal
        prefs.clockBackground = pick(b.ddClockBg)
        prefs.clockForeground = pick(b.ddClockFg)
        prefs.artworkMode = pick(b.ddArtwork)

        prefs.diagnosticMode = b.swDiag.isChecked
        prefs.diagnosticShowApiName = b.swDiagApi.isChecked
        prefs.hostsJoin = pick(b.ddHostsJoin)
        prefs.traceEnabled = b.swTrace.isChecked

        prefs.browsableStyle = ContentStyle.indexToValue(pick(b.ddBrowsable))
        prefs.playableStyle = ContentStyle.indexToValue(pick(b.ddPlayable))
        prefs.bufferProfile = pick(b.ddBuffer)
        prefs.metaDelaySeconds = Prefs.META_DELAY_CHOICES[pick(b.ddMetaDelay)]
        prefs.trackEnd = pick(b.ddTrackEnd)
        prefs.trackGuessMinutes = Prefs.TRACK_GUESS_CHOICES[pick(b.ddTrackGuess)]
        prefs.trackEndMarginSeconds = Prefs.TRACK_MARGIN_CHOICES[pick(b.ddTrackMargin)]
        prefs.newsMinutes = Prefs.NEWS_MINUTES_CHOICES[pick(b.ddNewsMinutes)]
        prefs.userM3uUrls = b.etM3u.text?.toString().orEmpty().lines()

        lifecycleScope.launch {
            StationRepository.get(this@SettingsActivity).refreshUserLists(force = true)
            Toast.makeText(this@SettingsActivity, R.string.opt_saved, Toast.LENGTH_SHORT).show()
        }
    }

    private companion object {
        const val STATE_IDS = "chosen_ids"
        const val STATE_PICKS = "chosen_picks"
    }
}
