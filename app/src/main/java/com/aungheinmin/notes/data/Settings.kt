package com.aungheinmin.notes.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

enum class ThemeMode { SYSTEM, LIGHT, DARK }

enum class NoteSort { EDITED, CREATED, TITLE }

/** The size of the text in the note editor; [scale] multiplies every line style's size and height. */
enum class TextSize(val scale: Float) { SMALL(0.85f), MEDIUM(1f), LARGE(1.2f) }

enum class AppLanguage(val tag: String?) { SYSTEM(null), ENGLISH("en"), BURMESE("my") }

/**
 * Theme, language, sort, grouping, ruled lines, note colors and text size follow the account through server sync;
 * whether this phone syncs, the automatic backup interval and the collapsed Pinned section stay with this phone.
 */
class Settings(context: Context, private val clock: () -> Long = System::currentTimeMillis) : SyncedSettings {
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

    private val _textSize = MutableStateFlow(enumPref(KEY_TEXT_SIZE, TextSize.MEDIUM))
    val textSize: StateFlow<TextSize> = _textSize.asStateFlow()

    private val _pinnedCollapsed = MutableStateFlow(prefs.getBoolean(KEY_PINNED_COLLAPSED, false))
    val pinnedCollapsed: StateFlow<Boolean> = _pinnedCollapsed.asStateFlow()

    private val _autoBackup = MutableStateFlow(enumPref(KEY_AUTO_BACKUP, AutoBackupInterval.DAILY))
    val autoBackup: StateFlow<AutoBackupInterval> = _autoBackup.asStateFlow()

    /** The person's own switch, on top of the server allowing the account to sync. */
    private val _syncOn = MutableStateFlow(prefs.getBoolean(KEY_SYNC_ON, true))
    val syncOn: StateFlow<Boolean> = _syncOn.asStateFlow()

    private val _language = MutableStateFlow(readLanguage(prefs))
    val language: StateFlow<AppLanguage> = _language.asStateFlow()

    private val _syncedChangedAt = MutableStateFlow(prefs.getLong(KEY_SYNCED_CHANGED_AT, 0))
    override val syncedChangedAt: Long get() = _syncedChangedAt.value
    override val syncedChangedAtFlow: Flow<Long> = _syncedChangedAt.asStateFlow()

    /**
     * Synced settings a newer version of the app added. The server replaces its whole copy with what a phone sends,
     * so these go back with it rather than being erased there.
     */
    @Volatile
    private var unknownSynced: Map<String, Any> = readUnknownSynced()

    init {
        // This version may know settings the one before it didn't, and sync won't bring them again.
        if (unknownSynced.keys.any { it in SYNC_KEYS }) applySynced(unknownSynced, syncedChangedAt)
    }

    fun setLanguage(language: AppLanguage) {
        // commit, not apply: the activity is recreated straight away and reads the language back while attaching.
        prefs.edit().putString(KEY_LANGUAGE, language.name).changed().commit()
        _language.value = language
    }

    fun setThemeMode(mode: ThemeMode) {
        prefs.edit().putString(KEY_THEME, mode.name).changed().apply()
        _themeMode.value = mode
    }

    fun setSort(sort: NoteSort) {
        prefs.edit().putString(KEY_SORT, sort.name).changed().apply()
        _sort.value = sort
    }

    fun setGroupByDate(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_GROUP_BY_DATE, enabled).changed().apply()
        _groupByDate.value = enabled
    }

    fun setLineDividers(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_LINE_DIVIDERS, enabled).changed().apply()
        _lineDividers.value = enabled
    }

    fun setNoteColors(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_NOTE_COLORS, enabled).changed().apply()
        _noteColors.value = enabled
    }

    fun setTextSize(size: TextSize) {
        prefs.edit().putString(KEY_TEXT_SIZE, size.name).changed().apply()
        _textSize.value = size
    }

    fun setPinnedCollapsed(collapsed: Boolean) {
        prefs.edit().putBoolean(KEY_PINNED_COLLAPSED, collapsed).apply()
        _pinnedCollapsed.value = collapsed
    }

    fun setAutoBackup(interval: AutoBackupInterval) {
        prefs.edit().putString(KEY_AUTO_BACKUP, interval.name).apply()
        _autoBackup.value = interval
    }

    fun setSyncOn(on: Boolean) {
        prefs.edit().putBoolean(KEY_SYNC_ON, on).apply()
        _syncOn.value = on
    }

    private fun SharedPreferences.Editor.changed(): SharedPreferences.Editor {
        // Never older than what was last taken from the server, even if this phone's clock is behind.
        val at = maxOf(clock(), _syncedChangedAt.value + 1)
        _syncedChangedAt.value = at
        return putLong(KEY_SYNCED_CHANGED_AT, at)
    }

    override fun syncedValues(): Map<String, Any> = unknownSynced + mapOf(
        SYNC_THEME to themeMode.value.name,
        SYNC_LANGUAGE to language.value.name,
        SYNC_SORT to sort.value.name,
        SYNC_GROUP_BY_DATE to groupByDate.value,
        SYNC_RULED_LINES to lineDividers.value,
        SYNC_NOTE_COLORS to noteColors.value,
        SYNC_TEXT_SIZE to textSize.value.name,
    )

    override fun applySynced(values: Map<String, Any>, changedAt: Long) {
        val edit = prefs.edit()
        val theme = (values[SYNC_THEME] as? String)?.let { v -> ThemeMode.entries.firstOrNull { it.name == v } }
        val language = (values[SYNC_LANGUAGE] as? String)?.let { v -> AppLanguage.entries.firstOrNull { it.name == v } }
        val sort = (values[SYNC_SORT] as? String)?.let { v -> NoteSort.entries.firstOrNull { it.name == v } }
        val groupByDate = values[SYNC_GROUP_BY_DATE] as? Boolean
        val ruledLines = values[SYNC_RULED_LINES] as? Boolean
        val noteColors = values[SYNC_NOTE_COLORS] as? Boolean
        val textSize = (values[SYNC_TEXT_SIZE] as? String)?.let { v -> TextSize.entries.firstOrNull { it.name == v } }
        theme?.let { edit.putString(KEY_THEME, it.name) }
        language?.let { edit.putString(KEY_LANGUAGE, it.name) }
        sort?.let { edit.putString(KEY_SORT, it.name) }
        groupByDate?.let { edit.putBoolean(KEY_GROUP_BY_DATE, it) }
        ruledLines?.let { edit.putBoolean(KEY_LINE_DIVIDERS, it) }
        noteColors?.let { edit.putBoolean(KEY_NOTE_COLORS, it) }
        textSize?.let { edit.putString(KEY_TEXT_SIZE, it.name) }
        unknownSynced = values - SYNC_KEYS
        edit.putString(KEY_UNKNOWN_SYNCED, JSONObject(unknownSynced).toString())
        // commit, for the same reason as setLanguage.
        edit.putLong(KEY_SYNCED_CHANGED_AT, changedAt).commit()
        _syncedChangedAt.value = changedAt
        theme?.let { _themeMode.value = it }
        sort?.let { _sort.value = it }
        groupByDate?.let { _groupByDate.value = it }
        ruledLines?.let { _lineDividers.value = it }
        noteColors?.let { _noteColors.value = it }
        textSize?.let { _textSize.value = it }
        language?.let { _language.value = it }
    }

    private fun readUnknownSynced(): Map<String, Any> = runCatching {
        val o = JSONObject(prefs.getString(KEY_UNKNOWN_SYNCED, null)!!)
        o.keys().asSequence().associateWith { o.get(it) }
    }.getOrDefault(emptyMap())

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
        private const val KEY_TEXT_SIZE = "text_size"
        private const val KEY_AUTO_BACKUP = "auto_backup"
        private const val KEY_SYNC_ON = "sync_on"
        private const val KEY_PINNED_COLLAPSED = "pinned_collapsed"
        private const val KEY_SYNCED_CHANGED_AT = "synced_changed_at"
        private const val KEY_UNKNOWN_SYNCED = "unknown_synced"

        /** The keys in the server's settings `values`. */
        const val SYNC_THEME = "theme"
        const val SYNC_LANGUAGE = "language"
        const val SYNC_SORT = "sort"
        const val SYNC_GROUP_BY_DATE = "groupByDate"
        const val SYNC_RULED_LINES = "ruledLines"
        const val SYNC_NOTE_COLORS = "noteColors"
        const val SYNC_TEXT_SIZE = "textSize"

        private val SYNC_KEYS = setOf(
            SYNC_THEME, SYNC_LANGUAGE, SYNC_SORT, SYNC_GROUP_BY_DATE, SYNC_RULED_LINES, SYNC_NOTE_COLORS, SYNC_TEXT_SIZE,
        )

        private fun readLanguage(prefs: SharedPreferences) =
            runCatching { AppLanguage.valueOf(prefs.getString(KEY_LANGUAGE, null)!!) }.getOrDefault(AppLanguage.SYSTEM)

        /** Read before the activity attaches, when [Settings] may not exist yet. */
        fun language(context: Context): AppLanguage =
            readLanguage(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE))
    }
}
