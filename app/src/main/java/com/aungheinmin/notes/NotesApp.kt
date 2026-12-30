package com.aungheinmin.notes

import android.app.Application
import com.aungheinmin.notes.data.AccountDeletion
import com.aungheinmin.notes.data.AccountRepository
import com.aungheinmin.notes.data.AccountState
import com.aungheinmin.notes.data.AuthApiException
import com.aungheinmin.notes.data.AutoBackup
import com.aungheinmin.notes.data.AutoBackupInterval
import com.aungheinmin.notes.data.Backups
import com.aungheinmin.notes.data.DriveSync
import com.aungheinmin.notes.data.HttpAuthApi
import com.aungheinmin.notes.data.HttpSyncTransport
import com.aungheinmin.notes.data.Kashy
import com.aungheinmin.notes.data.KashyClient
import com.aungheinmin.notes.data.NotesDatabase
import com.aungheinmin.notes.data.NotesRepository
import com.aungheinmin.notes.data.ServerSync
import com.aungheinmin.notes.data.SyncAccess
import com.aungheinmin.notes.data.SyncController
import com.aungheinmin.notes.data.SyncInfo
import com.aungheinmin.notes.data.Updater
import com.aungheinmin.notes.data.Vault
import com.aungheinmin.notes.data.Settings
import com.aungheinmin.notes.data.driveEmail
import com.aungheinmin.notes.ui.DriveBackupController
import com.aungheinmin.notes.ui.isGoogleSignInConfigured
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

class NotesApp : Application() {
    val vault: Vault by lazy { Vault.create(this) }
    private val database: NotesDatabase by lazy { NotesDatabase.create(this) }
    private val scope = MainScope()
    val kashy: Kashy by lazy { Kashy.create(this, KashyClient(this, BuildConfig.DEBUG), database.noteDao(), scope) }
    val repository: NotesRepository by lazy { NotesRepository(database, scope, vault, kashy) }
    private val driveSync: DriveSync by lazy { DriveSync(this, Backups(database), vault) }
    val drive: DriveBackupController by lazy {
        DriveBackupController(driveSync, vault, account.state, repository.scope)
    }
    val autoBackup: AutoBackup by lazy {
        AutoBackup(driveSync, account.state, { AutoBackupWorker.driveToken(this, it) })
    }
    val settings: Settings by lazy { Settings(this) }
    private val apiBaseUrl: String? get() = BuildConfig.API_BASE_URL.takeIf { isGoogleSignInConfigured && it.isNotBlank() }
    val account: AccountRepository by lazy {
        AccountRepository(this, apiBaseUrl?.let(::HttpAuthApi), enabled = isGoogleSignInConfigured)
    }
    private val serverSync: ServerSync? by lazy {
        apiBaseUrl?.let { ServerSync(database, HttpSyncTransport(it), settings) }
    }
    val sync: SyncController by lazy {
        SyncController(repository.scope, { account.sessionToken()?.takeIf { syncAllowed } }, account::onUnauthorized) { token ->
            try {
                account.sessionUserId()?.let { serverSync?.sync(token, it) }
            } catch (e: AuthApiException) {
                if (e.status == 403) account.refresh()
                throw e
            }
        }
    }
    private val syncAllowed: Boolean get() = account.syncAccess.value == SyncAccess.APPROVED && settings.syncOn.value

    /** Whether notes sync on this phone: signed in, approved on the server, and not switched off here. */
    val canSync: Flow<Boolean> by lazy {
        combine(account.state, account.syncAccess, settings.syncOn) { state, access, on ->
            state is AccountState.SignedIn && access == SyncAccess.APPROVED && on
        }.distinctUntilChanged()
    }
    /** Null in a build without the API URL, where there is no server account to delete. */
    val accountDeletion: AccountDeletion? by lazy {
        serverSync?.let { AccountDeletion(repository.scope, account, sync::stop, it::forget) }
    }
    val syncInfo: Flow<SyncInfo?> get() = serverSync?.info() ?: flowOf(null)

    /** Null in debug builds: they have their own key, so Android would refuse to put a release over one. */
    val updater: Updater? by lazy {
        if (BuildConfig.DEBUG) null else Updater(this, repository.scope, BuildConfig.VERSION_CODE)
    }

    /**
     * Looks for an update, sends Kashy the note names it hasn't taken yet, then syncs, or finds out whether an account
     * that can't yet has been approved; if so, [canSync] starts a sync.
     */
    fun onOpened() {
        repository.scope.launch { kashy.sendNames() }
        updater?.checkQuietly()
        if (account.syncAccess.value == SyncAccess.APPROVED) sync.sync() else repository.scope.launch { account.refresh() }
    }

    /** Set while the activity is only being recreated, so coming back from it isn't counted as opening the app. */
    var recreating = false

    override fun onCreate() {
        super.onCreate()
        repository.scope.launch { repository.purgeExpired() }
        repository.scope.launch {
            var first = true
            combine(account.state, settings.autoBackup) { state, interval ->
                if (state.driveEmail == null) AutoBackupInterval.OFF else interval
            }.distinctUntilChanged().collect {
                // Nothing to cancel at startup; a leftover run cancels itself. This keeps WorkManager unloaded then.
                if (!first || it != AutoBackupInterval.OFF) AutoBackupWorker.schedule(this@NotesApp, it)
                first = false
            }
        }
        repository.scope.launch {
            // What the server had is kept through signing out, under its account, and dropped only when another
            // account signs in; so what was deleted for good meanwhile still reaches the server afterwards.
            var first = true
            canSync.collect { can ->
                if (!can) {
                    sync.stop()
                } else {
                    account.sessionUserId()?.let { serverSync?.claim(it) }
                    // At startup, opening the app syncs; the process may only be up for a background backup.
                    if (!first) sync.sync()
                }
                first = false
            }
        }
    }
}
