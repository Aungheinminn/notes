package com.aungheinmin.notes

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/** The New note button in Quick Settings. */
class NewNoteTile : TileService() {
    override fun onStartListening() {
        // Never "on": it is a button, not a switch.
        qsTile?.apply { state = Tile.STATE_INACTIVE }?.updateTile()
    }

    override fun onClick() {
        if (isLocked) unlockAndRun(::openNewNote) else openNewNote()
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun openNewNote() {
        val intent = EntryActivity.open(this, EntryActivity.ACTION_NEW_NOTE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}
