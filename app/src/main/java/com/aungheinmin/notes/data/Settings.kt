package com.aungheinmin.notes.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ThemeMode { SYSTEM, LIGHT, DARK }

enum class NoteSort { EDITED, CREATED, TITLE }

enum class AppLanguage(val tag: String?) { SYSTEM(null), ENGLISH("en"), BURMESE("my") }

class Settings(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private val _themeMode = MutableStateFlow(enumPref(KEY_THEME, ThemeMode.SYSTEM))
    val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    private val _sort = MutableStateFlow(enumPref(KEY_SORT, NoteSort.EDITED))
    val sort: StateFlow<NoteSort> = _sort.asStateFlow()

    private val _groupByDate = MutableStateFlow(prefs.getBoolean(KEY_GROUP_BY_DATE, true))
    val groupByDate: StateFlow<Boolean> = _groupByDate.asStateFlow()

    private val _lineDividers = MutableStateFlow(prefs.getBoolean(KEY_LINE_DIVIDERS, false))
    val lineDividers: StateFlow<Boolean> = _lineDividers.asStateFlow()

    private val _noteColors = MutableStateFlow(prefs.getBoolean(KEY_NOTE_COLORS, true))
    val noteColors: StateFlow<Boolean> = _noteColors.asStateFlow()

    private val _pinnedCollapsed = MutableStateFlow(prefs.getBoolean(KEY_PINNED_COLLAPSED, false))
    val pinnedCollapsed: StateFlow<Boolean> = _pinnedCollapsed.asStateFlow()

    private val _autoBackup = MutableStateFlow(enumPref(KEY_AUTO_BACKUP, AutoBackupInterval.DAILY))
    val autoBackup: StateFlow<AutoBackupInterval> = _autoBackup.asStateFlow()

    private val _language = MutableStateFlow(readLanguage(prefs))
    val language: StateFlow<AppLanguage> = _language.asStateFlow()

    fun setLanguage(language: AppLanguage) {
        // commit, not apply: the activity is recreated straight away and reads the language back while attaching.
        prefs.edit().putString(KEY_LANGUAGE, language.name).commit()
        _language.value = language
    }

    fun setThemeMode(mode: ThemeMode) {
        prefs.edit().putString(KEY_THEME, mode.name).apply()
        _themeMode.value = mode
    }

    fun setSort(sort: NoteSort) {
        prefs.edit().putString(KEY_SORT, sort.name).apply()
        _sort.value = sort
    }

    fun setGroupByDate(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_GROUP_BY_DATE, enabled).apply()
        _groupByDate.value = enabled
    }

    fun setLineDividers(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_LINE_DIVIDERS, enabled).apply()
        _lineDividers.value = enabled
    }

    fun setNoteColors(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_NOTE_COLORS, enabled).apply()
        _noteColors.value = enabled
    }

    fun setPinnedCollapsed(collapsed: Boolean) {
        prefs.edit().putBoolean(KEY_PINNED_COLLAPSED, collapsed).apply()
        _pinnedCollapsed.value = collapsed
    }

    fun setAutoBackup(interval: AutoBackupInterval) {
        prefs.edit().putString(KEY_AUTO_BACKUP, interval.name).apply()
        _autoBackup.value = interval
    }

    private inline fun <reified T : Enum<T>> enumPref(key: String, default: T): T =
        runCatching { enumValueOf<T>(prefs.getString(key, null)!!) }.getOrDefault(default)

    companion object {
        private const val PREFS = "settings"
        private const val KEY_LANGUAGE = "language"
        private const val KEY_THEME = "theme_mode"
        private const val KEY_SORT = "sort"
        private const val KEY_GROUP_BY_DATE = "group_by_date"
        private const val KEY_LINE_DIVIDERS = "line_dividers"
        private const val KEY_NOTE_COLORS = "note_colors"
        private const val KEY_AUTO_BACKUP = "auto_backup"
        private const val KEY_PINNED_COLLAPSED = "pinned_collapsed"

        private fun readLanguage(prefs: SharedPreferences) =
            runCatching { AppLanguage.valueOf(prefs.getString(KEY_LANGUAGE, null)!!) }.getOrDefault(AppLanguage.SYSTEM)

        /** Read before the activity attaches, when [Settings] may not exist yet. */
        fun language(context: Context): AppLanguage =
            readLanguage(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE))
    }
}
