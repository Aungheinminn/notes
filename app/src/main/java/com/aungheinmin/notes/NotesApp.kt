package com.aungheinmin.notes

import android.app.Application
import com.aungheinmin.notes.data.AccountRepository
import com.aungheinmin.notes.data.AutoBackup
import com.aungheinmin.notes.data.AutoBackupInterval
import com.aungheinmin.notes.data.Backups
import com.aungheinmin.notes.data.DriveSync
import com.aungheinmin.notes.data.HttpAuthApi
import com.aungheinmin.notes.data.NotesDatabase
import com.aungheinmin.notes.data.NotesRepository
import com.aungheinmin.notes.data.Vault
import com.aungheinmin.notes.data.Settings
import com.aungheinmin.notes.data.driveEmail
import com.aungheinmin.notes.ui.DriveBackupController
import com.aungheinmin.notes.ui.isGoogleSignInConfigured
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

class NotesApp : Application() {
    val vault: Vault by lazy { Vault.create(this) }
    private val database: NotesDatabase by lazy { NotesDatabase.create(this) }
    val repository: NotesRepository by lazy { NotesRepository(database, MainScope(), vault) }
    private val driveSync: DriveSync by lazy { DriveSync(this, Backups(database), vault) }
    val drive: DriveBackupController by lazy {
        DriveBackupController(driveSync, vault, account.state, repository.scope)
    }
    val autoBackup: AutoBackup by lazy {
        AutoBackup(driveSync, account.state, { AutoBackupWorker.driveToken(this, it) })
    }
    val settings: Settings by lazy { Settings(this) }
    val account: AccountRepository by lazy {
        val api = if (isGoogleSignInConfigured && BuildConfig.API_BASE_URL.isNotBlank()) HttpAuthApi(BuildConfig.API_BASE_URL) else null
        AccountRepository(this, api, enabled = isGoogleSignInConfigured)
    }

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
    }
}
