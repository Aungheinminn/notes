package com.aungheinmin.notes.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import com.aungheinmin.notes.R
import com.aungheinmin.notes.data.NoteColor

/**
 * Whether note colors are on in Settings. When off the app shows and offers no colors anywhere, but every note keeps
 * the color it has, so turning them back on brings them all back.
 */
val LocalNoteColors = compositionLocalOf { true }

private class NotePalette(val swatchLight: Color, val swatchDark: Color)

private fun palette(color: NoteColor): NotePalette = when (color) {
    NoteColor.DEFAULT -> NotePalette(Color(0xFFE4E2DA), Color(0xFF48484A))
    NoteColor.RED -> NotePalette(Color(0xFFD14D41), Color(0xFFD14D41))
    NoteColor.ORANGE -> NotePalette(Color(0xFFDA702C), Color(0xFFDA702C))
    NoteColor.YELLOW -> NotePalette(Color(0xFFD0A215), Color(0xFFD0A215))
    NoteColor.GREEN -> NotePalette(Color(0xFF879A39), Color(0xFF879A39))
    NoteColor.TEAL -> NotePalette(Color(0xFF3AA99F), Color(0xFF3AA99F))
    NoteColor.BLUE -> NotePalette(Color(0xFF4385BE), Color(0xFF4385BE))
    NoteColor.PURPLE -> NotePalette(Color(0xFF8B7EC8), Color(0xFF8B7EC8))
    NoteColor.PINK -> NotePalette(Color(0xFFCE5D97), Color(0xFFCE5D97))
    NoteColor.GRAY -> NotePalette(Color(0xFF878580), Color(0xFF878580))
}

/** The solid color for this note color's picker swatch, filter chip dot and so on. */
val NoteColor.swatch: Color
    @Composable @ReadOnlyComposable
    get() = palette(this).let { if (LocalDarkTheme.current) it.swatchDark else it.swatchLight }

/** The card and editor bar background for a note with this color: the full swatch, or the normal card color. */
val NoteColor.tint: Color
    @Composable @ReadOnlyComposable
    get() = if (this == NoteColor.DEFAULT) MaterialTheme.colorScheme.surfaceContainer else swatch

/** Text and icons on [tint]. */
val NoteColor.onTint: Color
    @Composable @ReadOnlyComposable
    get() = if (this == NoteColor.DEFAULT) MaterialTheme.colorScheme.onSurface else onSwatch

/** Default and Yellow are pale, so a check drawn on them needs to be dark to show. */
val NoteColor.onSwatch: Color
    get() = if (this == NoteColor.DEFAULT || this == NoteColor.YELLOW) Color(0xFF1C1C1E) else Color.White

val NoteColor.label: Int
    get() = when (this) {
        NoteColor.DEFAULT -> R.string.note_color_default
        NoteColor.RED -> R.string.note_color_red
        NoteColor.ORANGE -> R.string.note_color_orange
        NoteColor.YELLOW -> R.string.note_color_yellow
        NoteColor.GREEN -> R.string.note_color_green
        NoteColor.TEAL -> R.string.note_color_teal
        NoteColor.BLUE -> R.string.note_color_blue
        NoteColor.PURPLE -> R.string.note_color_purple
        NoteColor.PINK -> R.string.note_color_pink
        NoteColor.GRAY -> R.string.note_color_gray
    }
