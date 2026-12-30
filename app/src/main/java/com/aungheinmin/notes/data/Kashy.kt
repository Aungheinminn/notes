package com.aungheinmin.notes.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONException
import org.json.JSONObject

sealed interface KashyState {
    /** Not on this phone, or too old to know notes. */
    data object Missing : KashyState
    data class Ready(val payments: List<Payment>) : KashyState

    /** It is there but its payments couldn't be read. */
    data object Failed : KashyState
}

/** Keeps the note names shown in Kashy right; see [Kashy]. */
interface KashyNames {
    /** Notes down that the names have to be sent, before a change that must not go missing. */
    fun remember(noteUids: List<String>, locked: Boolean)

    /** Notes it down and sends the names as the notes are now. */
    fun update(noteUids: List<String>, locked: Boolean)
}

/**
 * The app's side of budgets: the payments of a note, and the names of notes in Kashy.
 *
 * A name that has to change is kept in [prefs] until Kashy has taken it, as a uid rather than a name so that nothing
 * about a locked note is written down. [sendNames] tries again each time the app is opened; nothing runs in between.
 */
class Kashy(
    private val api: KashyApi,
    private val notes: NoteDao,
    private val prefs: SharedPreferences,
    private val scope: CoroutineScope,
) : KashyApi by api, KashyNames {
    /** The wallet the last expense went to; the next one starts on it. */
    var lastWallet: String?
        get() = prefs.getString(KEY_WALLET, null)
        set(value) = prefs.edit().putString(KEY_WALLET, value).apply()

    /** [noteUid]'s payments, read again on every change. Collect it anew on coming back to the app to look for Kashy again. */
    fun state(noteUid: String): Flow<KashyState> = channelFlow {
        if (!api.isInstalled()) {
            send(KashyState.Missing)
            return@channelFlow
        }
        api.changes().conflate().collect { send(readState(noteUid)) }
    }

    private suspend fun readState(noteUid: String): KashyState = try {
        KashyState.Ready(payments(noteUid))
    } catch (e: KashyException) {
        if (api.isInstalled()) KashyState.Failed else KashyState.Missing
    }

    override suspend fun payments(noteUid: String): List<Payment> =
        api.payments(noteUid).also { if (it.isNotEmpty()) markPaid(noteUid) }

    override suspend fun add(payment: Payment, noteUid: String, noteTitle: String) {
        api.add(payment, noteUid, noteTitle)
        markPaid(noteUid)
    }

    /** How many payments [note] leaves in Kashy when it is deleted; 0 for a locked note, or when Kashy can't say. */
    suspend fun paymentCount(note: Note): Int = when {
        note.locked || !mayHavePayments(note) -> 0
        else -> try {
            payments(note.uid).size
        } catch (e: KashyException) {
            0
        }
    }

    /** Sends [note]'s new title, if it may have payments to show it. */
    fun retitled(note: Note) {
        if (!note.locked && mayHavePayments(note)) update(listOf(note.uid), locked = false)
    }

    // Asking Kashy about every note would start its process each time a note without a budget is closed or deleted.
    private fun mayHavePayments(note: Note): Boolean = note.budget > 0 || note.uid in paidNotes()

    private fun paidNotes(): Set<String> = prefs.getStringSet(KEY_PAID, null).orEmpty()

    @Synchronized
    private fun markPaid(noteUid: String) {
        val paid = paidNotes()
        if (noteUid !in paid) prefs.edit().putStringSet(KEY_PAID, paid + noteUid).apply()
    }

    private class Waiting(val locked: Boolean, val stamp: String)

    override fun remember(noteUids: List<String>, locked: Boolean) {
        if (noteUids.isEmpty()) return
        changeWaiting { o -> noteUids.forEach { o.put(it, JSONObject().put("locked", locked).put("stamp", newUid())) } }
    }

    override fun update(noteUids: List<String>, locked: Boolean) {
        if (noteUids.isEmpty()) return
        remember(noteUids, locked)
        scope.launch { sendNames() }
    }

    private val sending = Mutex()

    /** Sends every name still waiting. One Kashy doesn't take stays for the next time. */
    suspend fun sendNames(): Unit = sending.withLock {
        val waiting = readWaiting()
        if (waiting.isEmpty() || !api.isInstalled()) return
        for ((uid, wanted) in waiting) {
            val note = notes.byUid(uid)
            val title = when {
                note != null -> if (note.locked) "" else kashyTitle(note.body)
                wanted.locked -> ""
                else -> null
            }
            try {
                if (title != null) api.setNoteTitle(uid, title)
            } catch (e: KashyException) {
                continue
            }
            // Locked or renamed again meanwhile, it has to go once more.
            changeWaiting { o -> if (o.optJSONObject(uid)?.optString("stamp") == wanted.stamp) o.remove(uid) }
        }
    }

    private fun waitingJson(): JSONObject = try {
        JSONObject(prefs.getString(KEY_NAMES, null) ?: "{}")
    } catch (e: JSONException) {
        JSONObject()
    }

    private fun readWaiting(): Map<String, Waiting> {
        val o = waitingJson()
        return o.keys().asSequence().toList().mapNotNull { uid ->
            o.optJSONObject(uid)?.let { uid to Waiting(it.optBoolean("locked"), it.optString("stamp")) }
        }.toMap()
    }

    // commit() so that a name to clear is on disk before its note is locked.
    @Synchronized
    private fun changeWaiting(change: (JSONObject) -> Unit) {
        prefs.edit().putString(KEY_NAMES, waitingJson().also(change).toString()).commit()
    }

    companion object {
        private const val PREFS = "kashy"
        private const val KEY_WALLET = "last_wallet"
        private const val KEY_PAID = "paid_notes"
        private const val KEY_NAMES = "names_to_send"

        fun create(context: Context, api: KashyApi, notes: NoteDao, scope: CoroutineScope) =
            Kashy(api, notes, context.getSharedPreferences(PREFS, Context.MODE_PRIVATE), scope)
    }
}
