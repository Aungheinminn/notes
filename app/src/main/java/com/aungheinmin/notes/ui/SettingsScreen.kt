package com.aungheinmin.notes.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.aungheinmin.notes.data.AccentColor
import com.aungheinmin.notes.ui.theme.swatch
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
    val accent by settings.accent.collectAsStateWithLifecycle()
    val sort by settings.sort.collectAsStateWithLifecycle()
    val groupByDate by settings.groupByDate.collectAsStateWithLifecycle()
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

            item { SectionHeader(stringResource(R.string.accent_color)) }
            item { AccentPicker(selected = accent, onSelect = settings::setAccent) }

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

@Composable
private fun AccentPicker(selected: AccentColor, onSelect: (AccentColor) -> Unit) {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(horizontal = 8.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
    ) {
        AccentColor.entries.forEach { accent ->
            val name = stringResource(accent.label)
            Column(
                Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .selectable(selected = accent == selected, role = Role.RadioButton) { onSelect(accent) }
                    .padding(6.dp)
                    .semantics { contentDescription = name },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(accent.swatch(dark))
                        .then(
                            if (accent == selected) {
                                Modifier.border(3.dp, MaterialTheme.colorScheme.surfaceContainer, CircleShape)
                            } else {
                                Modifier
                            },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (accent == selected) {
                        Icon(Icons.Filled.Check, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary)
                    }
                }
                Text(
                    name,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (accent == selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private val AccentColor.label: Int
    get() = when (this) {
        AccentColor.INDIGO -> R.string.accent_indigo
        AccentColor.TEAL -> R.string.accent_teal
        AccentColor.BLUE -> R.string.accent_blue
        AccentColor.CORAL -> R.string.accent_coral
        AccentColor.GOLD -> R.string.accent_gold
    }
