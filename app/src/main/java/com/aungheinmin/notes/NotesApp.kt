package com.aungheinmin.notes

import android.app.Application
import com.aungheinmin.notes.data.AccountRepository
import com.aungheinmin.notes.data.Backups
import com.aungheinmin.notes.data.DriveSync
import com.aungheinmin.notes.data.HttpAuthApi
import com.aungheinmin.notes.data.NotesDatabase
import com.aungheinmin.notes.data.NotesRepository
import com.aungheinmin.notes.data.Vault
import com.aungheinmin.notes.data.Settings
import com.aungheinmin.notes.ui.DriveBackupController
import com.aungheinmin.notes.ui.isGoogleSignInConfigured
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch

class NotesApp : Application() {
    val vault: Vault by lazy { Vault.create(this) }
    private val database: NotesDatabase by lazy { NotesDatabase.create(this) }
    val repository: NotesRepository by lazy { NotesRepository(database, MainScope(), vault) }
    val drive: DriveBackupController by lazy {
        DriveBackupController(DriveSync(this, Backups(database), vault), vault, account.state, repository.scope)
    }
    val settings: Settings by lazy { Settings(this) }
    val account: AccountRepository by lazy {
        AccountRepository(this, if (isGoogleSignInConfigured) HttpAuthApi(BuildConfig.API_BASE_URL) else null)
    }

    override fun onCreate() {
        super.onCreate()
        repository.scope.launch { repository.purgeExpired() }
    }
}
