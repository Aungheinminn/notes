package com.aungheinmin.notes.data

import android.content.Context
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

/** What Google told the phone about the account. It is shown in Settings and never sent to the server. */
data class GoogleProfile(val name: String?, val email: String?, val photoUrl: String?)

/**
 * The optional account session. Signing in only trades a Google ID token for the server's session token; no notes
 * leave the phone. An expired session reads as signed out.
 */
class AccountRepository(
    context: Context,
    private val api: AuthApi?,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(storedState())
    val state: StateFlow<AccountState> = _state.asStateFlow()

    val isConfigured: Boolean get() = api != null

    /** Returns false, and stays signed out, when the server can't be reached or rejects the token. */
    suspend fun signIn(idToken: String, profile: GoogleProfile): Boolean {
        val api = api ?: return false
        _state.value = AccountState.SigningIn
        var signedIn = false
        try {
            val session = api.signInWithGoogle(idToken)
            prefs.edit()
                .putString(KEY_TOKEN, session.token)
                .putLong(KEY_EXPIRES_AT, session.expiresAt)
                .putString(KEY_USER_ID, session.userId)
                .putString(KEY_NAME, profile.name)
                .putString(KEY_EMAIL, profile.email)
                .putString(KEY_PHOTO_URL, profile.photoUrl)
                .apply()
            signedIn = true
        } catch (e: IOException) {
        } finally {
            // Also runs if the caller is cancelled mid-request, so the row never stays stuck on "Signing in…".
            _state.value = if (signedIn) storedState() else AccountState.SignedOut
        }
        return _state.value is AccountState.SignedIn
    }

    fun signOut() {
        prefs.edit().clear().apply()
        _state.value = AccountState.SignedOut
    }

    /** Asks the server whether the session is still good. Only a definite no signs out; being offline doesn't. */
    suspend fun refresh() {
        val token = validToken()
        if (token == null) {
            if (_state.value is AccountState.SignedIn) signOut()
            return
        }
        try {
            api?.me(token)
        } catch (e: AuthApiException) {
            if (e.status == 401 && prefs.getString(KEY_TOKEN, null) == token) signOut()
        } catch (e: IOException) {
        }
    }

    private fun validToken(): String? {
        val token = prefs.getString(KEY_TOKEN, null) ?: return null
        return token.takeIf { prefs.getLong(KEY_EXPIRES_AT, 0) > now() }
    }

    private fun storedState(): AccountState {
        if (api == null) return AccountState.SignedOut
        if (validToken() == null) {
            if (prefs.contains(KEY_TOKEN)) prefs.edit().clear().apply()
            return AccountState.SignedOut
        }
        return AccountState.SignedIn(
            name = prefs.getString(KEY_NAME, null),
            email = prefs.getString(KEY_EMAIL, null),
            photoUrl = prefs.getString(KEY_PHOTO_URL, null),
        )
    }

    companion object {
        /** Kept out of backups and device transfer in res/xml, so a session never moves to another phone. */
        const val PREFS = "account"
        private const val KEY_TOKEN = "token"
        private const val KEY_EXPIRES_AT = "expires_at"
        private const val KEY_USER_ID = "user_id"
        private const val KEY_NAME = "name"
        private const val KEY_EMAIL = "email"
        private const val KEY_PHOTO_URL = "photo_url"
    }
}
