package com.aungheinmin.notes.ui

import android.content.Context
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.aungheinmin.notes.BuildConfig
import com.aungheinmin.notes.data.GoogleProfile
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException
import java.security.SecureRandom
import java.util.Base64

sealed interface GoogleSignInResult {
    data class Success(val idToken: String, val profile: GoogleProfile) : GoogleSignInResult
    data object Cancelled : GoogleSignInResult
    data object NoAccount : GoogleSignInResult
    data object Failed : GoogleSignInResult
}

/** Only the client ID is needed; without a server URL, signing in just remembers the account for Drive backup. */
val isGoogleSignInConfigured: Boolean
    get() = BuildConfig.GOOGLE_WEB_CLIENT_ID.isNotBlank()

/** Shows the system Google account sheet. [activity] must be an Activity context, or the sheet can't open. */
suspend fun requestGoogleSignIn(activity: Context, credentialManager: CredentialManager): GoogleSignInResult {
    val option = GetSignInWithGoogleOption.Builder(BuildConfig.GOOGLE_WEB_CLIENT_ID)
        .setNonce(newNonce())
        .build()
    val request = GetCredentialRequest.Builder().addCredentialOption(option).build()
    val credential = try {
        credentialManager.getCredential(activity, request).credential
    } catch (e: GetCredentialCancellationException) {
        return GoogleSignInResult.Cancelled
    } catch (e: NoCredentialException) {
        return GoogleSignInResult.NoAccount
    } catch (e: GetCredentialException) {
        return GoogleSignInResult.Failed
    }
    if (credential !is CustomCredential || credential.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
        return GoogleSignInResult.Failed
    }
    val google = try {
        GoogleIdTokenCredential.createFrom(credential.data)
    } catch (e: GoogleIdTokenParsingException) {
        return GoogleSignInResult.Failed
    }
    return GoogleSignInResult.Success(
        idToken = google.idToken,
        profile = GoogleProfile(
            name = google.displayName,
            email = google.email,
            photoUrl = google.profilePictureUri?.toString(),
        ),
    )
}

private fun newNonce(): String {
    val bytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
    return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
}
