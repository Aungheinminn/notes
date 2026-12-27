package com.aungheinmin.notes.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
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
class AccountRepositoryTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val prefs get() = context.getSharedPreferences(AccountRepository.PREFS, Context.MODE_PRIVATE)
    private val api = FakeAuthApi()
    private var now = 1_000L
    private val profile = GoogleProfile("Ada Lovelace", "ada@example.com", "https://example.com/ada.png")

    private fun repository() = AccountRepository(context, api) { now }

    @Before
    fun clear() {
        prefs.edit().clear().commit()
    }

    @Test
    fun signingInStoresTheSessionAndProfile() = runBlocking {
        val repository = repository()

        assertTrue(repository.signIn("google-token", profile))

        assertEquals("google-token", api.lastIdToken)
        assertEquals(AccountState.SignedIn("Ada Lovelace", "ada@example.com", "https://example.com/ada.png"), repository.state.value)
        assertEquals("jwt", prefs.getString("token", null))
        assertEquals("user-1", prefs.getString("user_id", null))
        assertEquals("user-1", repository.sessionUserId())
        assertEquals("jwt", repository.sessionToken())
        assertEquals(repository.state.value, repository().state.value)
    }

    @Test
    fun aServerErrorStaysSignedOut() = runBlocking {
        api.failure = AuthApiException(401, "invalid_google_token")
        val repository = repository()

        assertFalse(repository.signIn("google-token", profile))

        assertEquals(AccountState.SignedOut, repository.state.value)
        assertNull(prefs.getString("token", null))
    }

    @Test
    fun beingOfflineStaysSignedOut() = runBlocking {
        api.failure = IOException("offline")
        val repository = repository()

        assertFalse(repository.signIn("google-token", profile))

        assertEquals(AccountState.SignedOut, repository.state.value)
    }

    @Test
    fun signingOutClearsEverything() = runBlocking {
        val repository = repository()
        repository.signIn("google-token", profile)

        repository.signOut()

        assertEquals(AccountState.SignedOut, repository.state.value)
        assertTrue(prefs.all.isEmpty())
    }

    @Test
    fun anExpiredSessionReadsAsSignedOut() = runBlocking {
        repository().signIn("google-token", profile)
        now = api.expiresAt

        val repository = repository()

        assertEquals(AccountState.SignedOut, repository.state.value)
        assertTrue(prefs.all.isEmpty())
    }

    @Test
    fun refreshSignsOutWhenTheServerRejectsTheSession() = runBlocking {
        val repository = repository()
        repository.signIn("google-token", profile)
        api.failure = AuthApiException(401, "unauthorized")

        repository.refresh()

        assertEquals(AccountState.SignedOut, repository.state.value)
    }

    @Test
    fun refreshKeepsTheSessionWhenOffline() = runBlocking {
        val repository = repository()
        repository.signIn("google-token", profile)
        api.failure = IOException("offline")

        repository.refresh()

        assertTrue(repository.state.value is AccountState.SignedIn)
    }

    @Test
    fun withoutAnApiSignInDoesNothing() = runBlocking {
        val repository = AccountRepository(context, null) { now }

        assertFalse(repository.isConfigured)
        assertFalse(repository.signIn("google-token", profile))
        assertEquals(AccountState.SignedOut, repository.state.value)
    }

    @Test
    fun withoutAServerSignInRemembersTheGoogleAccount() = runBlocking {
        val repository = AccountRepository(context, null, enabled = true) { now }

        assertTrue(repository.isConfigured)
        assertTrue(repository.signIn("google-token", profile))
        assertEquals(AccountState.SignedIn("Ada Lovelace", "ada@example.com", "https://example.com/ada.png"), repository.state.value)
        assertNull(prefs.getString("token", null))

        now += 365L * 24 * 60 * 60 * 1000
        repository.refresh()
        assertEquals(repository.state.value, AccountRepository(context, null, enabled = true) { now }.state.value)

        repository.signOut()
        assertEquals(AccountState.SignedOut, AccountRepository(context, null, enabled = true) { now }.state.value)
    }

    @Test
    fun aLocalSignInStaysOnceAServerIsAdded() = runBlocking {
        AccountRepository(context, null, enabled = true) { now }.signIn("google-token", profile)

        assertTrue(repository().state.value is AccountState.SignedIn)
        assertEquals(SyncAccess.NONE, repository().syncAccess.value)
    }

    @Test
    fun anAccountTheServerDoesNotHaveSignsInOnThePhoneOnly() = runBlocking {
        api.access = null
        val repository = repository()

        assertTrue(repository.signIn("google-token", profile))

        assertEquals(SyncAccess.NONE, repository.syncAccess.value)
        assertNull(repository.sessionToken())
        api.failure = AuthApiException(401, "unauthorized")
        repository.refresh()
        now += 365L * 24 * 60 * 60 * 1000
        assertEquals(AccountState.SignedIn("Ada Lovelace", "ada@example.com", "https://example.com/ada.png"), repository.state.value)
        assertEquals(repository.state.value, repository().state.value)
    }

    @Test
    fun askingForSyncWaitsUntilItIsApproved() = runBlocking {
        api.access = null
        val repository = repository()
        repository.signIn("google-token", profile)
        val signedIn = repository.state.value

        assertEquals(SyncRequestResult.SENT, repository.requestSync("fresh-token", profile))

        assertEquals("fresh-token", api.lastIdToken)
        assertEquals(SyncAccess.REQUESTED, repository.syncAccess.value)
        assertEquals("jwt", repository.sessionToken())
        assertEquals(signedIn, repository.state.value)
        assertEquals(SyncAccess.REQUESTED, repository().syncAccess.value)

        api.access = SyncAccess.APPROVED
        repository.refresh()
        assertEquals(SyncAccess.APPROVED, repository.syncAccess.value)
        assertEquals(SyncAccess.APPROVED, repository().syncAccess.value)

        api.access = SyncAccess.BLOCKED
        repository.refresh()
        assertEquals(SyncAccess.BLOCKED, repository.syncAccess.value)
        assertTrue(repository.state.value is AccountState.SignedIn)

        repository.signOut()
        assertEquals(SyncAccess.NONE, repository.syncAccess.value)
    }

    @Test
    fun askingForSyncNeedsTheAccountSignedInHere() = runBlocking {
        api.access = null
        val repository = repository()
        repository.signIn("google-token", profile)

        assertEquals(SyncRequestResult.OTHER_ACCOUNT, repository.requestSync("other-token", profile.copy(email = "bob@example.com")))

        assertEquals("google-token", api.lastIdToken)
        assertEquals(SyncAccess.NONE, repository.syncAccess.value)
    }

    @Test
    fun aRequestThatFailsKeepsTheSignIn() = runBlocking {
        api.access = null
        val repository = repository()
        repository.signIn("google-token", profile)
        api.failure = IOException("offline")

        assertEquals(SyncRequestResult.FAILED, repository.requestSync("fresh-token", profile))

        assertEquals(SyncAccess.NONE, repository.syncAccess.value)
        assertTrue(repository.state.value is AccountState.SignedIn)
    }

    @Test
    fun aSessionFromBeforeApprovalKeepsSyncing() = runBlocking {
        repository().signIn("google-token", profile)
        prefs.edit().remove("sync_access").commit()

        assertEquals(SyncAccess.APPROVED, repository().syncAccess.value)
    }

    @Test
    fun parsesWhetherTheAccountMaySync() {
        assertEquals(SyncAccess.REQUESTED, parseSyncAccess("""{"id":"u","syncStatus":"requested"}"""))
        assertEquals(SyncAccess.BLOCKED, parseSyncAccess("""{"id":"u","syncStatus":"blocked"}"""))
        assertEquals(SyncAccess.NONE, parseSyncAccess("""{"id":"u","syncStatus":"something new"}"""))
        assertEquals(SyncAccess.APPROVED, parseSyncAccess("""{"id":"u"}"""))
    }

    @Test
    fun aStoredSessionReadsAsSignedOutWithoutAnApi() = runBlocking {
        repository().signIn("google-token", profile)

        assertEquals(AccountState.SignedOut, AccountRepository(context, null) { now }.state.value)
    }

    @Test
    fun parsesTheSignInResponse() {
        val session = parseAuthSession(
            """{"token":"jwt","expiresAt":"2026-01-02T03:04:05.000Z","user":{"id":"7c0e","syncStatus":"requested"}}""",
        )
        assertEquals(AuthSession("jwt", 1_767_323_045_000L, "7c0e", SyncAccess.REQUESTED), session)
    }

    @Test
    fun parsesAnOffsetExpiry() {
        val session = parseAuthSession("""{"token":"t","expiresAt":"2026-01-02T05:04:05+02:00","user":{"id":"u"}}""")
        assertEquals(1_767_323_045_000L, session.expiresAt)
    }

    @Test(expected = IOException::class)
    fun rejectsAResponseWithoutAToken() {
        parseAuthSession("""{"expiresAt":"2026-01-02T03:04:05Z","user":{"id":"u"}}""")
    }

    @Test(expected = IOException::class)
    fun rejectsABadExpiry() {
        parseAuthSession("""{"token":"t","expiresAt":"soon","user":{"id":"u"}}""")
    }

    @Test
    fun parsesTheErrorCode() {
        assertEquals("invalid_google_token", parseErrorCode("""{"error":"invalid_google_token","message":"Bad token"}"""))
        assertNull(parseErrorCode("<html>Bad gateway</html>"))
        assertNull(parseErrorCode(""))
    }

    private class FakeAuthApi : AuthApi {
        var failure: IOException? = null
        var lastIdToken: String? = null
        /** Null for an account the server doesn't have. */
        var access: SyncAccess? = SyncAccess.APPROVED
        val expiresAt = 1_000_000L

        override suspend fun signInWithGoogle(idToken: String): AuthSession? {
            failure?.let { throw it }
            lastIdToken = idToken
            return access?.let { AuthSession("jwt", expiresAt, "user-1", it) }
        }

        override suspend fun requestSync(idToken: String): AuthSession {
            failure?.let { throw it }
            lastIdToken = idToken
            access = access ?: SyncAccess.REQUESTED
            return AuthSession("jwt", expiresAt, "user-1", access!!)
        }

        override suspend fun me(token: String): SyncAccess {
            failure?.let { throw it }
            return access!!
        }

        override suspend fun deleteMe(token: String) {
            failure?.let { throw it }
        }
    }
}
