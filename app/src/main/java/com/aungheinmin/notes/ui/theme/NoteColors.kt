package com.aungheinmin.notes.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import com.aungheinmin.notes.R
import com.aungheinmin.notes.data.NoteColor

/**
 * [swatch] is the solid color shown in the picker. [tintLight] and [tintDark] are the soft card backgrounds;
 * the dark ones are deep and muted so white text stays readable on them.
 */
private class NotePalette(val swatchLight: Color, val swatchDark: Color, val tintLight: Color?, val tintDark: Color?)

private fun palette(color: NoteColor): NotePalette = when (color) {
    NoteColor.DEFAULT -> NotePalette(Color(0xFFE4E2DA), Color(0xFF48484A), null, null)
    NoteColor.RED -> NotePalette(Color(0xFFD14D41), Color(0xFFD14D41), Color(0xFFF6E0DD), Color(0xFF331C1A))
    NoteColor.ORANGE -> NotePalette(Color(0xFFDA702C), Color(0xFFDA702C), Color(0xFFF7E6D8), Color(0xFF302217))
    NoteColor.YELLOW -> NotePalette(Color(0xFFD0A215), Color(0xFFD0A215), Color(0xFFF4EACA), Color(0xFF2C2613))
    NoteColor.GREEN -> NotePalette(Color(0xFF879A39), Color(0xFF879A39), Color(0xFFE5EAD2), Color(0xFF232817))
    NoteColor.TEAL -> NotePalette(Color(0xFF3AA99F), Color(0xFF3AA99F), Color(0xFFDCEDE9), Color(0xFF16292A))
    NoteColor.BLUE -> NotePalette(Color(0xFF4385BE), Color(0xFF4385BE), Color(0xFFDFE9F5), Color(0xFF19253A))
    NoteColor.PURPLE -> NotePalette(Color(0xFF8B7EC8), Color(0xFF8B7EC8), Color(0xFFE7E2F3), Color(0xFF241F36))
    NoteColor.PINK -> NotePalette(Color(0xFFCE5D97), Color(0xFFCE5D97), Color(0xFFF4E0EA), Color(0xFF2F1C27))
    NoteColor.GRAY -> NotePalette(Color(0xFF878580), Color(0xFF878580), Color(0xFFE5E3DE), Color(0xFF343330))
}

/** The solid color for this note color's picker swatch, filter chip dot and so on. */
val NoteColor.swatch: Color
    @Composable @ReadOnlyComposable
    get() = palette(this).let { if (LocalDarkTheme.current) it.swatchDark else it.swatchLight }

/** The card background for a note with this color; Default is the normal card color. */
val NoteColor.tint: Color
    @Composable @ReadOnlyComposable
    get() = palette(this).let { if (LocalDarkTheme.current) it.tintDark else it.tintLight }
        ?: MaterialTheme.colorScheme.surfaceContainer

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
