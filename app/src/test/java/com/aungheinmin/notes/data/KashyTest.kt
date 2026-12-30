package com.aungheinmin.notes.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private class FakeKashy : KashyApi {
    var installed = true
    var failing = false
    val payments = mutableListOf<Payment>()
    val titles = mutableListOf<Pair<String, String>>()
    var reads = 0

    private fun check() {
        if (failing || !installed) throw KashyException("Down")
    }

    override suspend fun isInstalled() = installed
    override suspend fun wallets(): List<KashyWallet> = emptyList()
    override suspend fun payments(noteUid: String): List<Payment> {
        check()
        reads++
        return payments.toList()
    }

    override suspend fun add(payment: Payment, noteUid: String, noteTitle: String) {
        check()
        payments += payment
    }

    override suspend fun update(uid: String, amount: Long?, name: String?, walletUid: String?) = true
    override suspend fun delete(uid: String) = true
    override suspend fun setNoteTitle(noteUid: String, title: String) {
        check()
        titles += noteUid to title
    }

    override fun changes(): Flow<Unit> = flowOf(Unit)
}

@RunWith(RobolectricTestRunner::class)
// SDK 35+ needs JDK 21 under Robolectric; CI runs JDK 17.
@Config(sdk = [34])
class KashyTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val prefs = context.getSharedPreferences("kashy-test", Context.MODE_PRIVATE)
    private val name = "kashy-test.db"
    private val api = FakeKashy()
    private lateinit var database: NotesDatabase
    private lateinit var kashy: Kashy
    private lateinit var repository: NotesRepository

    @Before
    fun open() {
        context.deleteDatabase(name)
        prefs.edit().clear().commit()
        database = NotesDatabase.create(context, name)
        start()
    }

    /** As after the app was closed and opened again. */
    private fun start() {
        // Nothing sent in the background, so each test says when names go out.
        val idle = CoroutineScope(Dispatchers.Unconfined).also { it.coroutineContext[kotlinx.coroutines.Job]!!.cancel() }
        kashy = Kashy(api, database.noteDao(), prefs, idle)
        repository = NotesRepository(database, CoroutineScope(Dispatchers.Unconfined), kashyNames = kashy) { 1_000L }
    }

    @After
    fun close() {
        database.close()
        context.deleteDatabase(name)
    }

    private suspend fun trip(): Note = repository.get(repository.createNote(DEFAULT_FOLDER_ID, "Bagan trip\nHotel"))!!

    @Test
    fun lockingClearsTheNameAndUnlockingSetsItAgain() = runBlocking {
        val note = trip()
        repository.lock(listOf(note.id))
        kashy.sendNames()
        repository.unlock(listOf(note.id))
        kashy.sendNames()
        kashy.sendNames()
        assertEquals(listOf(note.uid to "", note.uid to "Bagan trip"), api.titles)
    }

    @Test
    fun aNameThatCouldNotBeClearedIsClearedLater() = runBlocking {
        val note = trip()
        api.installed = false
        repository.lock(listOf(note.id))
        kashy.sendNames()
        api.installed = true
        api.failing = true
        kashy.sendNames()
        assertEquals(emptyList<Pair<String, String>>(), api.titles)
        assertFalse(prefs.all.values.any { it.toString().contains("Bagan") })

        start()
        api.failing = false
        repository.delete(listOf(note.id))
        repository.deleteForever(listOf(note.id))
        kashy.sendNames()
        assertEquals(listOf(note.uid to ""), api.titles)
    }

    @Test
    fun onlyANoteThatMayHavePaymentsTellsKashyItsNewTitle() = runBlocking {
        val note = trip()
        kashy.retitled(note)
        kashy.sendNames()
        assertTrue(api.titles.isEmpty())

        kashy.retitled(note.copy(budget = 100))
        kashy.sendNames()
        assertEquals(listOf(note.uid to "Bagan trip"), api.titles)

        // The budget is gone but its payments aren't.
        kashy.add(Payment("p", "Bus", 100, "default", 1), note.uid, "Bagan trip")
        kashy.retitled(note)
        kashy.sendNames()
        assertEquals(2, api.titles.size)
    }

    @Test
    fun deletingAsksOnlyAboutNotesWithPaymentsAndNeverLockedOnes() = runBlocking {
        val note = trip()
        api.payments += Payment("p", "Bus", 100, "default", 1)
        assertEquals(0, kashy.paymentCount(note))
        assertEquals(0, api.reads)
        assertEquals(1, kashy.paymentCount(note.copy(budget = 100)))
        assertEquals(0, kashy.paymentCount(note.copy(budget = 100, locked = true)))
        api.failing = true
        assertEquals(0, kashy.paymentCount(note.copy(budget = 100)))
    }

    @Test
    fun theStateSaysWhetherKashyIsThere() = runBlocking {
        assertEquals(KashyState.Ready(emptyList()), kashy.state("n").first())
        api.failing = true
        assertEquals(KashyState.Failed, kashy.state("n").first())
        api.installed = false
        assertEquals(KashyState.Missing, kashy.state("n").first())
    }
}
