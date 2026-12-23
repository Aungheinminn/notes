package com.aungheinmin.notes.ui

import android.accounts.Account
import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.aungheinmin.notes.data.DRIVE_APPDATA_SCOPE
import com.aungheinmin.notes.data.DRIVE_FILE_SCOPE
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Scope

/**
 * Asks Google for access to the app's hidden Drive folder and its own files in My Drive; the sign-in ID token
 * doesn't grant it. Google shows a consent sheet the first time and answers straight away after that. [email]
 * is the signed-in account; without one, nothing is requested.
 * Returns a function that starts the request and hands the access token to `onToken`.
 */
@Composable
fun rememberDriveAccess(email: String?, onFailed: () -> Unit): ((String) -> Unit) -> Unit {
    val context = LocalContext.current
    val currentEmail by rememberUpdatedState(email)
    val failed by rememberUpdatedState(onFailed)
    var pending by remember { mutableStateOf<((String) -> Unit)?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        val then = pending
        pending = null
        if (result.resultCode != Activity.RESULT_OK || then == null) return@rememberLauncherForActivityResult
        val token = try {
            Identity.getAuthorizationClient(context).getAuthorizationResultFromIntent(result.data).accessToken
        } catch (e: ApiException) {
            null
        }
        if (token != null) then(token) else failed()
    }
    return request@{ onToken ->
        if (email == null) return@request
        // Google can answer after a sign-out, or after someone else has signed in.
        val then = { token: String -> if (currentEmail == email) onToken(token) }
        Identity.getAuthorizationClient(context).authorize(driveAuthorization(email))
            .addOnSuccessListener { result ->
                val intent = result.pendingIntent
                val token = result.accessToken
                when {
                    result.hasResolution() && intent != null -> {
                        pending = then
                        launcher.launch(IntentSenderRequest.Builder(intent.intentSender).build())
                    }
                    token != null -> then(token)
                    else -> failed()
                }
            }
            .addOnFailureListener { if (currentEmail == email) failed() }
    }
}

fun driveAuthorization(email: String): AuthorizationRequest = AuthorizationRequest.builder()
    .setRequestedScopes(listOf(Scope(DRIVE_APPDATA_SCOPE), Scope(DRIVE_FILE_SCOPE)))
    .setAccount(Account(email, "com.google"))
    .build()
