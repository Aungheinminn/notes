package com.aungheinmin.notes

import android.app.Application
import com.aungheinmin.notes.data.NotesDatabase
import com.aungheinmin.notes.data.NotesRepository
import com.aungheinmin.notes.data.Settings
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch

class NotesApp : Application() {
    val repository: NotesRepository by lazy { NotesRepository(NotesDatabase.create(this), MainScope()) }
    val settings: Settings by lazy { Settings(this) }

    override fun onCreate() {
        super.onCreate()
        repository.scope.launch { repository.purgeExpired() }
    }
}
