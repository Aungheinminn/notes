package com.aungheinmin.notes.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aungheinmin.notes.R
import com.aungheinmin.notes.data.NotesRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private const val SAVE_DELAY_MS = 400L

/**
 * [noteId] null starts a new note in [folderId]. [draftKey] identifies this editor across recreation; see
 * [NotesRepository.draft]. [onNoteCreated] lets the caller remember the id once a new note is first saved.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(
    repository: NotesRepository,
    draftKey: String,
    noteId: Long?,
    folderId: Long,
    onNoteCreated: (Long) -> Unit,
    onClose: () -> Unit,
) {
    val draft = remember(draftKey) { repository.draft(draftKey, noteId, folderId) }
    val id by draft.id.collectAsStateWithLifecycle()
    LaunchedEffect(id) { id?.let(onNoteCreated) }
    val note by remember(id) { id?.let(repository::note) ?: flowOf(null) }.collectAsStateWithLifecycle(null)

    var text by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue()) }
    var loaded by rememberSaveable { mutableStateOf(noteId == null) }
    LaunchedEffect(Unit) {
        if (!loaded && noteId != null) {
            text = TextFieldValue(repository.get(noteId)?.body.orEmpty())
            loaded = true
        }
    }

    LaunchedEffect(text.text, loaded) {
        if (!loaded) return@LaunchedEffect
        delay(SAVE_DELAY_MS)
        val body = text.text
        // Launched outside this effect so typing again can't cancel an insert halfway and insert the note twice.
        repository.scope.launch { draft.save(body) }
    }

    val latestText by rememberUpdatedState(text.text)
    val latestLoaded by rememberUpdatedState(loaded)
    DisposableEffect(draft) {
        onDispose { if (latestLoaded) repository.scope.launch { draft.save(latestText) } }
    }

    val close = {
        if (loaded) {
            val body = text.text
            repository.scope.launch {
                draft.close(body)
                repository.releaseDraft(draftKey)
            }
        } else {
            repository.releaseDraft(draftKey)
        }
        onClose()
    }
    BackHandler(onBack = close)

    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    var editing by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { if (noteId == null) focus.requestFocus() }

    val primary = MaterialTheme.colorScheme.primary
    val titleStyle = SpanStyle(fontSize = MaterialTheme.typography.headlineSmall.fontSize, fontWeight = FontWeight.Bold)
    val transformation = remember(titleStyle) { FirstLineTitle(titleStyle) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {},
                navigationIcon = {
                    IconButton(onClick = close) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back), tint = primary)
                    }
                },
                actions = {
                    val current = note
                    if (current != null) {
                        IconButton(onClick = { repository.scope.launch { repository.setPinned(current.id, !current.pinned) } }) {
                            Icon(
                                NotesIcons.PushPin,
                                contentDescription = stringResource(if (current.pinned) R.string.unpin else R.string.pin),
                                tint = if (current.pinned) primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(onClick = {
                            val body = text.text
                            repository.scope.launch {
                                draft.save(body)
                                draft.id.value?.let { repository.delete(listOf(it)) }
                                repository.releaseDraft(draftKey)
                            }
                            onClose()
                        }) {
                            Icon(Icons.Outlined.Delete, contentDescription = stringResource(R.string.delete), tint = primary)
                        }
                    }
                    if (editing) {
                        TextButton(onClick = { focusManager.clearFocus() }) { Text(stringResource(R.string.done)) }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            )
        },
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding(),
        ) {
            note?.let {
                Text(
                    formatEditedAt(it.updatedAt),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                )
            }
            if (loaded) {
                BasicTextField(
                    value = text,
                    onValueChange = { text = it },
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(primary),
                    visualTransformation = transformation,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 20.dp, vertical = 4.dp)
                        .focusRequester(focus)
                        .onFocusChanged { editing = it.isFocused },
                )
            }
        }
    }
}

@Composable
private fun formatEditedAt(millis: Long): String {
    val locale = LocalConfiguration.current.locales[0]
    return DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
        .withLocale(locale)
        .format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()))
}

/** Shows the first line as a bold title, the way Apple Notes does, without storing any formatting. */
private class FirstLineTitle(private val style: SpanStyle) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val end = text.indexOf('\n').let { if (it < 0) text.length else it }
        val styled = AnnotatedString.Builder(text).apply { if (end > 0) addStyle(style, 0, end) }.toAnnotatedString()
        return TransformedText(styled, OffsetMapping.Identity)
    }
}
