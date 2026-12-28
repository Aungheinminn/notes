package com.aungheinmin.notes

import android.content.Context
import android.content.Intent
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.aungheinmin.notes.data.DEFAULT_FOLDER_ID
import com.aungheinmin.notes.data.Note
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
// SDK 35+ needs JDK 21 under Robolectric; CI runs JDK 17.
@Config(sdk = [34])
class EntryActivityTest {
    private val app: NotesApp = ApplicationProvider.getApplicationContext<Context>() as NotesApp

    private fun share(text: String?, subject: String? = null) = Intent(app, EntryActivity::class.java)
        .setAction(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text).putExtra(Intent.EXTRA_SUBJECT, subject)

    /** What [intent] makes the app's own window start with. */
    private fun passedOn(intent: Intent): Intent {
        val entry = Robolectric.buildActivity(EntryActivity::class.java, intent).create()
        assertTrue(entry.get().isFinishing)
        return shadowOf(entry.get()).nextStartedActivity.also { assertEquals(MainActivity::class.java.name, it.component!!.className) }
    }

    private fun notes(): List<Note> = runBlocking { app.repository.notes(null, "").first() }

    private fun waitFor(done: () -> Boolean) {
        val until = System.currentTimeMillis() + 10_000
        while (!done() && System.currentTimeMillis() < until) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
        assertTrue(done())
    }

    @Test
    fun whatIsSharedBecomesOneNoteInTheDefaultFolder() {
        val intent = passedOn(share("https://example.com/soup", "Easy noodle soup"))
        val main = Robolectric.buildActivity(MainActivity::class.java, intent).setup()
        waitFor { notes().isNotEmpty() }
        main.pause().stop().destroy()

        // From Recents, Android starts the closed window with the same intent again.
        val again = Intent(intent).addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)
        val reopened = Robolectric.buildActivity(MainActivity::class.java, again).setup()
        repeat(20) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(10) }
        reopened.pause().stop().destroy()

        assertEquals(listOf("Easy noodle soup\nhttps://example.com/soup"), notes().map { it.body })
        assertEquals(DEFAULT_FOLDER_ID, notes().single().folderId)
    }

    @Test
    fun sharingWhileTheAppIsOpenUsesTheSameWindow() {
        val main = Robolectric.buildActivity(MainActivity::class.java).setup()
        main.newIntent(passedOn(share("From a chat")))
        waitFor { notes().any { it.body == "From a chat" } }
        main.pause().stop().destroy()
    }

    @Test
    fun theShortcutStartsANewNoteAndLeavesNothingWhenItStaysEmpty() {
        val intent = passedOn(Intent(app, EntryActivity::class.java).setAction(EntryActivity.ACTION_NEW_NOTE))
        assertEquals(EntryActivity.ACTION_NEW_NOTE, intent.action)
        val main = Robolectric.buildActivity(MainActivity::class.java, intent).setup()
        repeat(20) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(10) }
        main.pause().stop().destroy()
        assertTrue(notes().isEmpty())
    }
}
