package net.mspanc.twinsenradio.ui

import android.content.Context
import android.view.LayoutInflater
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import androidx.appcompat.app.AlertDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import net.mspanc.twinsenradio.R
import net.mspanc.twinsenradio.data.Prefs
import net.mspanc.twinsenradio.data.Station
import net.mspanc.twinsenradio.databinding.DialogRenameBinding

/**
 * Renaming a station straight from the list.
 *
 * The name typed here is the one shown everywhere - the list, the browse tree
 * in the car, the dashboard - exactly as typed: the point of renaming
 * "Smooth FM 91.5 - Melbourne" is that nothing of ours shortens it again.
 */
object RenameDialog {

    fun show(context: Context, prefs: Prefs, station: Station, onRenamed: () -> Unit) {
        val b = DialogRenameBinding.inflate(LayoutInflater.from(context))
        b.name.setText(station.name)
        b.name.selectAll()
        // The original under the field: a catalog name has usually been
        // shortened already, and without this there's no telling that from a
        // name somebody typed - nor copying the original back.
        station.catalogName?.let {
            b.original.text = context.getString(R.string.info_original_name, it)
            b.original.visibility = android.view.View.VISIBLE
        }

        fun save(typed: String) {
            // Unchanged - not even a write, or a shortened catalog name would
            // turn into a "typed" one and stop following the shortening rule.
            if (typed.trim() == station.name) return
            prefs.renameStation(station, typed)
            onRenamed()
        }

        val builder = MaterialAlertDialogBuilder(context)
            .setTitle(R.string.rename_title)
            .setView(b.root)
            .setPositiveButton(R.string.rename_save) { _, _ -> save(b.name.text?.toString().orEmpty()) }
            .setNegativeButton(R.string.action_cancel, null)
        // Only a station that has a name of the user's own has one to give up
        if (station.renamed) {
            builder.setNeutralButton(R.string.rename_restore) { _, _ ->
                prefs.renameStation(station, "")
                onRenamed()
            }
        }
        val dialog = builder.create()
        b.name.setOnEditorActionListener { _, actionId, _ ->
            if (actionId != EditorInfo.IME_ACTION_DONE) return@setOnEditorActionListener false
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
            true
        }
        // The keyboard straight away - the dialog exists to type into
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        dialog.show()
        b.name.requestFocus()
    }
}
