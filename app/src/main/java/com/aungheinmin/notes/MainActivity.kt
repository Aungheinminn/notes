package com.aungheinmin.notes

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aungheinmin.notes.data.AppLanguage
import com.aungheinmin.notes.data.DEFAULT_FOLDER_ID
import com.aungheinmin.notes.data.NoteColor
import com.aungheinmin.notes.data.Settings
import com.aungheinmin.notes.ui.EditorScreen
import com.aungheinmin.notes.ui.FoldersScreen
import com.aungheinmin.notes.ui.LabelsScreen
import com.aungheinmin.notes.ui.NotesScreen
import com.aungheinmin.notes.ui.RecentlyDeletedScreen
import com.aungheinmin.notes.ui.SettingsScreen
import com.aungheinmin.notes.ui.theme.LocalNoteColors
import com.aungheinmin.notes.ui.theme.isDarkTheme
import com.aungheinmin.notes.ui.theme.NotesTheme
import java.io.Serializable
import java.util.Locale
import java.util.UUID

/** Serializable so the back stack survives rotation and process death through rememberSaveable. */
private sealed interface Screen : Serializable {
    data object Folders : Screen
    data class Notes(
        val folderId: Long?,
        val focusSearch: Boolean = false,
        val color: NoteColor? = null,
        val labelId: Long? = null,
    ) : Screen
    data class Editor(val draftKey: String, val noteId: Long?, val folderId: Long, val labelId: Long? = null) : Screen
    data object Labels : Screen
    data object RecentlyDeleted : Screen
    data object Settings : Screen
}

class MainActivity : ComponentActivity() {
    private lateinit var startLanguage: AppLanguage

    override fun attachBaseContext(newBase: Context) {
        startLanguage = Settings.language(newBase)
        val tag = startLanguage.tag
        if (tag == null) {
            Locale.setDefault(newBase.resources.configuration.locales[0])
            super.attachBaseContext(newBase)
            return
        }
        val locale = Locale.forLanguageTag(tag)
        Locale.setDefault(locale)
        val config = Configuration(newBase.resources.configuration).apply { setLocale(locale) }
        super.attachBaseContext(newBase.createConfigurationContext(config))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as NotesApp
        val repository = app.repository
        val settings = app.settings
        val account = app.account
        setContent {
            val themeMode by settings.themeMode.collectAsStateWithLifecycle()
            val sort by settings.sort.collectAsStateWithLifecycle()
            val groupByDate by settings.groupByDate.collectAsStateWithLifecycle()
            val lineDividers by settings.lineDividers.collectAsStateWithLifecycle()
            val noteColors by settings.noteColors.collectAsStateWithLifecycle()
            val language by settings.language.collectAsStateWithLifecycle()
            LaunchedEffect(language) { if (language != startLanguage) recreate() }
            val dark = isDarkTheme(themeMode)
            // enableEdgeToEdge() alone follows the system theme, so the bar icons would vanish when the app's
            // theme is set the other way.
            DisposableEffect(dark) {
                val style = if (dark) {
                    SystemBarStyle.dark(Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                onDispose {}
            }
            NotesTheme(dark) { CompositionLocalProvider(LocalNoteColors provides noteColors) {
                var stack by rememberSaveable { mutableStateOf<List<Screen>>(listOf(Screen.Folders)) }
                val push = { s: Screen -> stack = stack + s }
                val pop = {
                    val rest = stack.dropLast(1)
                    // A search opened from the home or Labels screen is gone once the note leaves composition (its
                    // query isn't kept), so leaving a note opened from it goes back to where the search started.
                    val searchBelow = stack.last() is Screen.Editor && (rest.lastOrNull() as? Screen.Notes)?.focusSearch == true
                    stack = if (searchBelow) rest.dropLast(1) else rest
                }
                val newNote = { folderId: Long, labelId: Long? -> push(Screen.Editor(UUID.randomUUID().toString(), null, folderId, labelId)) }
                BackHandler(enabled = stack.size > 1, onBack = pop)

                when (val screen = stack.last()) {
                    is Screen.Folders -> FoldersScreen(
                        repository = repository,
                        onOpenFolder = { push(Screen.Notes(it)) },
                        onOpenColor = { push(Screen.Notes(null, color = it)) },
                        onOpenRecentlyDeleted = { push(Screen.RecentlyDeleted) },
                        onOpenLabels = { push(Screen.Labels) },
                        onNewNote = { newNote(DEFAULT_FOLDER_ID, null) },
                        onOpenSettings = { push(Screen.Settings) },
                        onSearch = { push(Screen.Notes(null, focusSearch = true)) },
                    )
                    is Screen.Notes -> NotesScreen(
                        repository = repository,
                        folderId = screen.folderId,
                        labelId = screen.labelId,
                        sort = sort,
                        groupByDate = groupByDate,
                        focusSearch = screen.focusSearch,
                        initialColor = screen.color,
                        onBack = pop,
                        onOpenNote = { push(Screen.Editor(UUID.randomUUID().toString(), it.id, it.folderId)) },
                        onNewNote = { newNote(screen.folderId ?: DEFAULT_FOLDER_ID, screen.labelId) },
                    )
                    is Screen.Editor -> key(screen.draftKey) {
                        EditorScreen(
                            repository = repository,
                            draftKey = screen.draftKey,
                            noteId = screen.noteId,
                            folderId = screen.folderId,
                            labelId = screen.labelId,
                            lineDividers = lineDividers,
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
                    is Screen.Labels -> LabelsScreen(
                        repository = repository,
                        onBack = pop,
                        onOpenLabel = { push(Screen.Notes(null, labelId = it)) },
                        onNewNote = { newNote(DEFAULT_FOLDER_ID, null) },
                        onSearch = { push(Screen.Notes(null, focusSearch = true)) },
                    )
                    is Screen.RecentlyDeleted -> RecentlyDeletedScreen(repository = repository, onBack = pop)
                    is Screen.Settings -> SettingsScreen(settings = settings, account = account, onBack = pop)
                }
            } }
        }
    }
}
