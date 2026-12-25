package com.aungheinmin.notes.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
// SDK 35+ needs JDK 21 under Robolectric; CI runs JDK 17.
@Config(sdk = [34])
class SettingsSyncTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private var now = 1_000L

    @Before
    fun clear() {
        context.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun onlyTheAccountSettingsCountAsChanges() {
        val settings = Settings(context) { now }
        settings.setPinnedCollapsed(true)
        settings.setAutoBackup(AutoBackupInterval.WEEKLY)
        assertEquals(0L, settings.syncedChangedAt)

        now = 2_000
        settings.setThemeMode(ThemeMode.DARK)
        assertEquals(2_000L, settings.syncedChangedAt)
        now = 3_000
        settings.setLineDividers(true)
        assertEquals(3_000L, settings.syncedChangedAt)
        assertEquals(
            mapOf(
                "theme" to "DARK",
                "language" to "SYSTEM",
                "sort" to "EDITED",
                "groupByDate" to true,
                "ruledLines" to true,
                "noteColors" to true,
            ),
            settings.syncedValues(),
        )
    }

    @Test
    fun valuesFromTheServerAreTakenAndKept() {
        val settings = Settings(context) { now }
        settings.applySynced(
            mapOf(
                "theme" to "LIGHT",
                "language" to "BURMESE",
                "sort" to "TITLE",
                "groupByDate" to false,
                "ruledLines" to true,
                "noteColors" to "not a boolean",
                "somethingNew" to "ignored",
            ),
            changedAt = 5_000,
        )
        assertEquals(ThemeMode.LIGHT, settings.themeMode.value)
        assertEquals(AppLanguage.BURMESE, settings.language.value)
        assertEquals(NoteSort.TITLE, settings.sort.value)
        assertEquals(false, settings.groupByDate.value)
        assertEquals(true, settings.lineDividers.value)
        assertEquals(true, settings.noteColors.value)
        assertEquals(5_000L, settings.syncedChangedAt)

        val again = Settings(context) { now }
        assertEquals(ThemeMode.LIGHT, again.themeMode.value)
        assertEquals(AppLanguage.BURMESE, Settings.language(context))
        assertEquals(5_000L, again.syncedChangedAt)

        // A phone whose clock is behind still makes a change newer than what it took from the server.
        now = 100
        again.setSort(NoteSort.CREATED)
        assertEquals(5_001L, again.syncedChangedAt)
    }
}
