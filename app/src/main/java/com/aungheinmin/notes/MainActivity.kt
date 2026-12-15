package com.aungheinmin.notes

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.aungheinmin.notes.data.DEFAULT_FOLDER_ID
import com.aungheinmin.notes.ui.EditorScreen
import com.aungheinmin.notes.ui.FoldersScreen
import com.aungheinmin.notes.ui.NotesScreen
import com.aungheinmin.notes.ui.RecentlyDeletedScreen
import com.aungheinmin.notes.ui.theme.NotesTheme
import java.io.Serializable
import java.util.UUID

/** Serializable so the back stack survives rotation and process death through rememberSaveable. */
private sealed interface Screen : Serializable {
    data object Folders : Screen
    data class Notes(val folderId: Long?) : Screen
    data class Editor(val draftKey: String, val noteId: Long?, val folderId: Long) : Screen
    data object RecentlyDeleted : Screen
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val repository = (application as NotesApp).repository
        setContent {
            NotesTheme {
                var stack by rememberSaveable { mutableStateOf<List<Screen>>(listOf(Screen.Folders)) }
                val push = { s: Screen -> stack = stack + s }
                val pop = { stack = stack.dropLast(1) }
                val newNote = { folderId: Long -> push(Screen.Editor(UUID.randomUUID().toString(), null, folderId)) }
                BackHandler(enabled = stack.size > 1, onBack = pop)

                when (val screen = stack.last()) {
                    is Screen.Folders -> FoldersScreen(
                        repository = repository,
                        onOpenFolder = { push(Screen.Notes(it)) },
                        onOpenRecentlyDeleted = { push(Screen.RecentlyDeleted) },
                        onNewNote = { newNote(DEFAULT_FOLDER_ID) },
                    )
                    is Screen.Notes -> NotesScreen(
                        repository = repository,
                        folderId = screen.folderId,
                        onBack = pop,
                        onOpenNote = { push(Screen.Editor(UUID.randomUUID().toString(), it.id, it.folderId)) },
                        onNewNote = { newNote(screen.folderId ?: DEFAULT_FOLDER_ID) },
                    )
                    is Screen.Editor -> key(screen.draftKey) {
                        EditorScreen(
                            repository = repository,
                            draftKey = screen.draftKey,
                            noteId = screen.noteId,
                            folderId = screen.folderId,
                            onNoteCreated = { id ->
                                // Recorded in the saved back stack so a restored process reopens this note
                                // instead of starting another one.
                                val top = stack.last()
                                if (top is Screen.Editor && top.draftKey == screen.draftKey && top.noteId != id) {
                                    stack = stack.dropLast(1) + top.copy(noteId = id)
                                }
                            },
                            onClose = pop,
                        )
                    }
                    is Screen.RecentlyDeleted -> RecentlyDeletedScreen(repository = repository, onBack = pop)
                }
            }
        }
    }
}
