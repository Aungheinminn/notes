package com.aungheinmin.notes.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.IOException

sealed interface AccountState {
    data object SignedOut : AccountState
    data object SigningIn : AccountState
    data class SignedIn(val name: String?, val email: String?, val photoUrl: String?) : AccountState
}

/** The Google account Drive backup belongs to; null means Drive is off. */
val AccountState.driveEmail: String? get() = (this as? AccountState.SignedIn)?.email

/** What Google told the phone about the account. Only shown in Settings: the server reads the email from the ID token. */
data class GoogleProfile(val name: String?, val email: String?, val photoUrl: String?)

enum class SyncRequestResult { SENT, OTHER_ACCOUNT, FAILED }

/**
 * The optional account session. Signing in remembers the Google account on the phone, which is all Drive backup
 * needs. With a server [api] it also trades the Google ID token for a session token, if the server has the account
 * already, and an expired session reads as signed out. The server gets an account only when the person asks for
 * sync with [requestSync], and notes sync, through [ServerSync], only once [syncAccess] is approved. Locked notes
 * never go to the server.
 */
class AccountRepository(
    context: Context,
    private val api: AuthApi?,
    private val enabled: Boolean = api != null,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(storedState())
    val state: StateFlow<AccountState> = _state.asStateFlow()

    private val _syncAccess = MutableStateFlow(storedAccess())
    val syncAccess: StateFlow<SyncAccess> = _syncAccess.asStateFlow()

    val isConfigured: Boolean get() = enabled

    /** Whether there is a server to ask for sync. */
    val syncsNotes: Boolean get() = api != null

    /** The server session token, or null when there is no live session. */
    fun sessionToken(): String? = if (api == null) null else validToken()

    /** The server account of the live session, which server sync state is kept under. */
    fun sessionUserId(): String? = sessionToken()?.let { prefs.getString(KEY_USER_ID, null) }

    /** The server turned [token] down with 401; signs out unless a newer session has replaced it since. */
    fun onUnauthorized(token: String) {
        if (prefs.getString(KEY_TOKEN, null) == token) signOut()
    }

    /** Returns false, and stays signed out, when the server can't be reached or rejects the token. */
    suspend fun signIn(idToken: String, profile: GoogleProfile): Boolean {
        if (!enabled) return false
        if (api == null) {
            storeLocal(profile)
            _state.value = storedState()
            return _state.value is AccountState.SignedIn
        }
        _state.value = AccountState.SigningIn
        var signedIn = false
        try {
            val session = api.signInWithGoogle(idToken)
            if (session == null) storeLocal(profile) else storeSession(session, profile)
            signedIn = true
        } catch (e: IOException) {
        } finally {
            // Also runs if the caller is cancelled mid-request, so the row never stays stuck on "Signing in…".
            _syncAccess.value = storedAccess()
            _state.value = if (signedIn) storedState() else AccountState.SignedOut
        }
        return _state.value is AccountState.SignedIn
    }

    /** Asks the server for sync, with a fresh [idToken] that must be for the account signed in here. */
    suspend fun requestSync(idToken: String, profile: GoogleProfile): SyncRequestResult {
        val api = api ?: return SyncRequestResult.FAILED
        val before = _state.value as? AccountState.SignedIn ?: return SyncRequestResult.FAILED
        if (before.email != null && !before.email.equals(profile.email, ignoreCase = true)) return SyncRequestResult.OTHER_ACCOUNT
        val session = try {
            api.requestSync(idToken)
        } catch (e: IOException) {
            return SyncRequestResult.FAILED
        }
        // Signed out, or into another account, while the request was out.
        if (_state.value != before) return SyncRequestResult.FAILED
        storeSession(session, profile)
        _syncAccess.value = storedAccess()
        _state.value = storedState()
        return SyncRequestResult.SENT
    }

    fun signOut() {
        prefs.edit().clear().apply()
        _syncAccess.value = SyncAccess.NONE
        _state.value = AccountState.SignedOut
    }

    /**
     * Asks the server whether the session is still good, and whether it may sync. Only a definite no signs out;
     * being offline doesn't.
     */
    suspend fun refresh() {
        if (api == null) return
        val token = validToken()
        if (token == null) {
            if (prefs.contains(KEY_TOKEN)) signOut()
            return
        }
        try {
            val access = api.me(token)
            if (prefs.getString(KEY_TOKEN, null) != token) return
            prefs.edit().putString(KEY_SYNC_ACCESS, access.name).apply()
            _syncAccess.value = access
        } catch (e: AuthApiException) {
            if (e.status == 401 && prefs.getString(KEY_TOKEN, null) == token) signOut()
        } catch (e: IOException) {
        }
    }

    /**
     * Deletes the server account of the live session with `DELETE /api/me`, without signing out. True once it is
     * gone, which a 401 also means: the session or the account no longer exists. False on a network error or any
     * other error status, so the person stays signed in and can try again.
     */
    suspend fun deleteServerAccount(): Boolean {
        val api = api ?: return false
        val token = validToken() ?: return false
        return try {
            api.deleteMe(token)
            true
        } catch (e: AuthApiException) {
            e.status == 401
        } catch (e: IOException) {
            false
        }
    }

    private fun validToken(): String? {
        val token = prefs.getString(KEY_TOKEN, null) ?: return null
        return token.takeIf { prefs.getLong(KEY_EXPIRES_AT, 0) > now() }
    }

    private fun storedState(): AccountState {
        if (api == null || !prefs.contains(KEY_TOKEN)) {
            if (!enabled || !prefs.getBoolean(KEY_LOCAL, false) || prefs.getString(KEY_EMAIL, null) == null) {
                return AccountState.SignedOut
            }
        } else if (validToken() == null) {
            prefs.edit().clear().apply()
            return AccountState.SignedOut
        }
        return AccountState.SignedIn(
            name = prefs.getString(KEY_NAME, null),
            email = prefs.getString(KEY_EMAIL, null),
            photoUrl = prefs.getString(KEY_PHOTO_URL, null),
        )
    }

    // A session stored before sync needed approval has no access with it, and could sync.
    private fun storedAccess(): SyncAccess {
        if (sessionToken() == null) return SyncAccess.NONE
        val stored = prefs.getString(KEY_SYNC_ACCESS, null) ?: return SyncAccess.APPROVED
        return SyncAccess.entries.firstOrNull { it.name == stored } ?: SyncAccess.NONE
    }

    private fun storeLocal(profile: GoogleProfile) =
        prefs.edit().clear().putBoolean(KEY_LOCAL, true).putProfile(profile).apply()

    private fun storeSession(session: AuthSession, profile: GoogleProfile) = prefs.edit()
        .remove(KEY_LOCAL)
        .putString(KEY_TOKEN, session.token)
        .putLong(KEY_EXPIRES_AT, session.expiresAt)
        .putString(KEY_USER_ID, session.userId)
        .putString(KEY_SYNC_ACCESS, session.syncAccess.name)
        .putProfile(profile)
        .apply()

    private fun SharedPreferences.Editor.putProfile(profile: GoogleProfile) = this
        .putString(KEY_NAME, profile.name)
        .putString(KEY_EMAIL, profile.email)
        .putString(KEY_PHOTO_URL, profile.photoUrl)

    companion object {
        /** Kept out of backups and device transfer in res/xml, so a session never moves to another phone. */
        const val PREFS = "account"
        private const val KEY_TOKEN = "token"
        private const val KEY_EXPIRES_AT = "expires_at"
        private const val KEY_USER_ID = "user_id"
        private const val KEY_SYNC_ACCESS = "sync_access"
        private const val KEY_NAME = "name"
        private const val KEY_EMAIL = "email"
        private const val KEY_PHOTO_URL = "photo_url"
        private const val KEY_LOCAL = "local"
    }
}
