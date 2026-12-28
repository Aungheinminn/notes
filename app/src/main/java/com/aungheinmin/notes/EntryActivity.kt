package com.aungheinmin.notes

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import com.aungheinmin.notes.data.sharedNoteBody

/**
 * Takes what other apps share, and the New note shortcut and tile, and passes it on to the app's own window. Shares
 * open in the sharing app's task, so without this step they would start a second copy of the app there.
 */
class EntryActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        startActivity(
            if (intent.action == Intent.ACTION_SEND) {
                val body = sharedNoteBody(
                    intent.getCharSequenceExtra(Intent.EXTRA_SUBJECT)?.toString() ?: intent.getCharSequenceExtra(Intent.EXTRA_TITLE)?.toString(),
                    intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString(),
                )
                open(this, ACTION_SAVE_SHARED).putExtra(EXTRA_BODY, body)
            } else {
                open(this, ACTION_NEW_NOTE)
            },
        )
        finish()
    }

    companion object {
        const val ACTION_NEW_NOTE = "com.aungheinmin.notes.NEW_NOTE"
        const val ACTION_SAVE_SHARED = "com.aungheinmin.notes.SAVE_SHARED"
        const val EXTRA_BODY = "body"

        fun open(context: Context, action: String): Intent = Intent(context, MainActivity::class.java)
            .setAction(action)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }
}
