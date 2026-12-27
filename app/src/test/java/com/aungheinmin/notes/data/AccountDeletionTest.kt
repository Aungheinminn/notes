package com.aungheinmin.notes.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
// SDK 35+ needs JDK 21 under Robolectric; CI runs JDK 17.
@Config(sdk = [34])
class AccountDeletionTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val events = mutableListOf<String>()
    private val api = FakeAuthApi()
    private val account = AccountRepository(context, api) { 1_000L }
    private val phone = TestPhone(context, "account-deletion.db".also { context.deleteDatabase(it) })
    private val dao = phone.database.syncDao()
    private val settings = FakeSettings()
    private var server = FakeSyncServer()
    private val sync get() = ServerSync(phone.database, server, settings, clock = { phone.now })
    private val deletion = AccountDeletion(
        scope = CoroutineScope(Dispatchers.Unconfined),
        account = account,
        stopSync = { events += "stop" },
        forgetSyncState = { sync.forget() },
    )
    private val profile = GoogleProfile("Ada Lovelace", "ada@example.com", null)

    @Before
    fun clearAccount() {
        context.getSharedPreferences(AccountRepository.PREFS, Context.MODE_PRIVATE).edit().clear().commit()
    }

    @After
    fun close() {
        phone.database.close()
        context.deleteDatabase(phone.name)
    }

    /** Signed in and synced, with a note deleted for good since that the server still has. */
    private suspend fun signedInWithSyncState() {
        assertTrue(account.signIn("google-token", profile))
        val old = phone.repository.createNote(DEFAULT_FOLDER_ID, "Old")
        phone.repository.createNote(DEFAULT_FOLDER_ID, "Keep")
        settings.change(Settings.SYNC_THEME, "DARK", 900)
        sync.sync(account.sessionToken()!!, account.sessionUserId()!!)
        phone.now = 2_000
        phone.repository.delete(listOf(old))
        phone.repository.deleteForever(listOf(old))
        events.clear()
    }

    private suspend fun assertNoSyncState() {
        assertTrue(dao.synced().isEmpty())
        assertNull(dao.meta())
    }

    @Test
    fun deletedClearsTheSyncStateAndSignsOut() = runBlocking {
        signedInWithSyncState()

        assertEquals(true, deletion.delete())

        assertEquals(listOf("stop", "delete jwt"), events.take(2))
        assertEquals(AccountState.SignedOut, account.state.value)
        assertNull(account.sessionToken())
        assertNoSyncState()
        assertEquals(setOf("Keep"), phone.notes().map { it.body }.toSet())
        assertFalse(deletion.running.value)
    }

    @Test
    fun anAccountTheServerNoLongerKnowsCountsAsDeleted() = runBlocking {
        signedInWithSyncState()
        api.deleteFailure = AuthApiException(401, "unauthorized")

        assertEquals(true, deletion.delete())

        assertEquals(AccountState.SignedOut, account.state.value)
        assertNoSyncState()
    }

    @Test
    fun aNetworkErrorKeepsEverything() = runBlocking {
        signedInWithSyncState()
        val before = dao.meta()!!
        val synced = dao.synced().toSet()
        api.deleteFailure = IOException("offline")

        assertEquals(false, deletion.delete())

        assertTrue(account.state.value is AccountState.SignedIn)
        assertEquals("jwt", account.sessionToken())
        assertEquals(before, dao.meta())
        assertEquals("user-1", before.userId)
        assertTrue(before.cursor > 0 && before.lastSyncAt > 0 && before.settingsAt > 0)
        assertEquals(synced, dao.synced().toSet())
        assertFalse(deletion.running.value)
    }

    @Test
    fun aServerErrorKeepsEverything() = runBlocking {
        signedInWithSyncState()
        val before = dao.meta()
        api.deleteFailure = AuthApiException(503, null)

        assertEquals(false, deletion.delete())

        assertTrue(account.state.value is AccountState.SignedIn)
        assertEquals(before, dao.meta())
    }

    @Test
    fun signingBackIntoTheSameAccountStartsFreshAndSendsNoDeletions() = runBlocking {
        signedInWithSyncState()
        deletion.delete()

        // The server dropped everything; the same Google account may well get the same user ID back.
        server = FakeSyncServer()
        assertTrue(account.signIn("google-token", profile))
        val userId = account.sessionUserId()!!
        assertEquals("user-1", userId)
        sync.claim(userId)
        phone.now = 3_000
        sync.sync(account.sessionToken()!!, userId)

        assertEquals(0L, server.requests.first().since)
        assertTrue(server.requests.all { it.deleted.isEmpty() })
        assertTrue(server.tombstones.isEmpty())
        assertEquals(listOf("Keep"), server.notes.map { it.body })
        assertEquals("DARK", server.storedSettings?.values?.get(Settings.SYNC_THEME))
    }

    @Test
    fun aSecondTapWhileDeletingIsIgnored() = runBlocking {
        signedInWithSyncState()
        val gate = CompletableDeferred<Unit>()
        api.gate = gate

        val first = async { deletion.delete() }
        yield()
        assertTrue(deletion.running.value)
        assertNull(deletion.delete())
        gate.complete(Unit)

        assertEquals(true, first.await())
        assertEquals(1, events.count { it.startsWith("delete") })
    }

    @Test
    fun withoutASessionNothingIsDeleted() = runBlocking {
        assertEquals(false, deletion.delete())
        assertTrue(events.none { it.startsWith("delete") })
        assertEquals(AccountState.SignedOut, account.state.value)
    }

    private inner class FakeAuthApi : AuthApi {
        var deleteFailure: IOException? = null
        var gate: CompletableDeferred<Unit>? = null

        override suspend fun signInWithGoogle(idToken: String) = AuthSession("jwt", 1_000_000L, "user-1", SyncAccess.APPROVED)

        override suspend fun requestSync(idToken: String) = signInWithGoogle(idToken)

        override suspend fun me(token: String) = SyncAccess.APPROVED

        override suspend fun deleteMe(token: String) {
            events += "delete $token"
            gate?.await()
            deleteFailure?.let { throw it }
        }
    }
}
