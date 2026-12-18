package com.aungheinmin.notes.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aungheinmin.notes.R
import com.aungheinmin.notes.data.NoteSort
import com.aungheinmin.notes.data.Settings
import com.aungheinmin.notes.data.ThemeMode

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(settings: Settings, onBack: () -> Unit) {
    val themeMode by settings.themeMode.collectAsStateWithLifecycle()
    val sort by settings.sort.collectAsStateWithLifecycle()
    val groupByDate by settings.groupByDate.collectAsStateWithLifecycle()
    val lineDividers by settings.lineDividers.collectAsStateWithLifecycle()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    val themes = listOf(
        ThemeMode.SYSTEM to stringResource(R.string.theme_system),
        ThemeMode.LIGHT to stringResource(R.string.theme_light),
        ThemeMode.DARK to stringResource(R.string.theme_dark),
    )
    val sorts = listOf(
        NoteSort.EDITED to stringResource(R.string.sort_edited),
        NoteSort.CREATED to stringResource(R.string.sort_created),
        NoteSort.TITLE to stringResource(R.string.sort_title),
    )

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = { Text(stringResource(R.string.settings)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.back),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                },
                scrollBehavior = scrollBehavior,
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    scrolledContainerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(bottom = 24.dp),
        ) {
            item { SectionHeader(stringResource(R.string.appearance)) }
            themes.forEachIndexed { i, (mode, label) ->
                item {
                    ChoiceRow(i, themes.size, label, selected = themeMode == mode) { settings.setThemeMode(mode) }
                }
            }

            item { SectionHeader(stringResource(R.string.sort_by)) }
            sorts.forEachIndexed { i, (value, label) ->
                item {
                    ChoiceRow(i, sorts.size, label, selected = sort == value) { settings.setSort(value) }
                }
            }

            item {
                val enabled = sort != NoteSort.TITLE
                Box(Modifier.padding(top = 20.dp)) {
                    GroupedRow(index = 0, count = 1, onClick = { if (enabled) settings.setGroupByDate(!groupByDate) }) {
                        Text(
                            stringResource(R.string.group_by_date),
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        Switch(
                            checked = groupByDate && enabled,
                            onCheckedChange = { settings.setGroupByDate(it) },
                            enabled = enabled,
                        )
                    }
                }
                if (!enabled) Footnote(stringResource(R.string.group_by_date_title_hint))
            }

            item { SectionHeader(stringResource(R.string.editor_section)) }
            item {
                GroupedRow(index = 0, count = 1, onClick = { settings.setLineDividers(!lineDividers) }) {
                    Text(stringResource(R.string.line_dividers), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    Switch(checked = lineDividers, onCheckedChange = { settings.setLineDividers(it) })
                }
                Footnote(stringResource(R.string.line_dividers_hint))
            }

            item { Footnote(stringResource(R.string.settings_footer), top = 24.dp) }
        }
    }
}

@Composable
private fun ChoiceRow(index: Int, count: Int, label: String, selected: Boolean, onClick: () -> Unit) {
    GroupedRow(index = index, count = count, onClick = onClick) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        if (selected) Icon(Icons.Filled.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun Footnote(text: String, top: Dp = 8.dp) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 32.dp, end = 32.dp, top = top),
    )
}
