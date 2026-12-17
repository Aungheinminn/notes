package com.aungheinmin.notes.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ThemeMode { SYSTEM, LIGHT, DARK }

enum class NoteSort { EDITED, CREATED, TITLE }

enum class AccentColor { INDIGO, TEAL, BLUE, CORAL, GOLD }

class Settings(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private val _themeMode = MutableStateFlow(enumPref(KEY_THEME, ThemeMode.SYSTEM))
    val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    private val _accent = MutableStateFlow(enumPref(KEY_ACCENT, AccentColor.CORAL))
    val accent: StateFlow<AccentColor> = _accent.asStateFlow()

    private val _sort = MutableStateFlow(enumPref(KEY_SORT, NoteSort.EDITED))
    val sort: StateFlow<NoteSort> = _sort.asStateFlow()

    private val _groupByDate = MutableStateFlow(prefs.getBoolean(KEY_GROUP_BY_DATE, true))
    val groupByDate: StateFlow<Boolean> = _groupByDate.asStateFlow()

    fun setThemeMode(mode: ThemeMode) {
        prefs.edit().putString(KEY_THEME, mode.name).apply()
        _themeMode.value = mode
    }

    fun setAccent(accent: AccentColor) {
        prefs.edit().putString(KEY_ACCENT, accent.name).apply()
        _accent.value = accent
    }

    fun setSort(sort: NoteSort) {
        prefs.edit().putString(KEY_SORT, sort.name).apply()
        _sort.value = sort
    }

    fun setGroupByDate(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_GROUP_BY_DATE, enabled).apply()
        _groupByDate.value = enabled
    }

    private inline fun <reified T : Enum<T>> enumPref(key: String, default: T): T =
        runCatching { enumValueOf<T>(prefs.getString(key, null)!!) }.getOrDefault(default)

    private companion object {
        const val PREFS = "settings"
        const val KEY_THEME = "theme_mode"
        const val KEY_ACCENT = "accent"
        const val KEY_SORT = "sort"
        const val KEY_GROUP_BY_DATE = "group_by_date"
    }
}
