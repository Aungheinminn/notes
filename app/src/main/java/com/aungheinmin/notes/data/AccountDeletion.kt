package com.aungheinmin.notes.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Deletes the server account behind Settings → Account → Delete account. Runs in [scope] rather than the
 * caller's, so leaving Settings mid-request doesn't leave the server account gone while this phone still thinks
 * it is signed in. Notes on the phone and the Google Drive backup are left alone.
 */
class AccountDeletion(
    private val scope: CoroutineScope,
    private val account: AccountRepository,
    private val stopSync: suspend () -> Unit,
    private val forgetSyncState: suspend () -> Unit,
) {
    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running.asStateFlow()

    /**
     * True once the account is gone and this phone is signed out with no sync state left; false, with nothing
     * changed, when the server couldn't be reached or failed. Null when a deletion is already running.
     */
    suspend fun delete(): Boolean? {
        if (!_running.compareAndSet(expect = false, update = true)) return null
        return scope.async {
            try {
                stopSync()
                if (!account.deleteServerAccount()) return@async false
                account.signOut()
                // A sync started while the request was out would put the account's tag back on the sync state; with
                // the session gone no new one can start, so stopping now leaves nothing to write after the clear.
                stopSync()
                forgetSyncState()
                true
            } finally {
                _running.value = false
            }
        }.await()
    }
}
