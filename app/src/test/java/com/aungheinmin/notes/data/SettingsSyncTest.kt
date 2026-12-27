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
        settings.setSyncOn(false)
        assertEquals(false, Settings(context) { now }.syncOn.value)
        assertEquals(0L, settings.syncedChangedAt)

        now = 2_000
        settings.setThemeMode(ThemeMode.DARK)
        assertEquals(2_000L, settings.syncedChangedAt)
        now = 3_000
        settings.setLineDividers(true)
        assertEquals(3_000L, settings.syncedChangedAt)
        now = 4_000
        settings.setTextSize(TextSize.LARGE)
        assertEquals(4_000L, settings.syncedChangedAt)
        assertEquals(
            mapOf(
                "theme" to "DARK",
                "language" to "SYSTEM",
                "sort" to "EDITED",
                "groupByDate" to true,
                "ruledLines" to true,
                "noteColors" to true,
                "textSize" to "LARGE",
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
                "textSize" to "SMALL",
                "somethingNew" to "kept",
            ),
            changedAt = 5_000,
        )
        assertEquals(ThemeMode.LIGHT, settings.themeMode.value)
        assertEquals(AppLanguage.BURMESE, settings.language.value)
        assertEquals(NoteSort.TITLE, settings.sort.value)
        assertEquals(false, settings.groupByDate.value)
        assertEquals(true, settings.lineDividers.value)
        assertEquals(true, settings.noteColors.value)
        assertEquals(TextSize.SMALL, settings.textSize.value)
        assertEquals(5_000L, settings.syncedChangedAt)

        val again = Settings(context) { now }
        assertEquals(ThemeMode.LIGHT, again.themeMode.value)
        assertEquals(TextSize.SMALL, again.textSize.value)
        assertEquals(AppLanguage.BURMESE, Settings.language(context))
        assertEquals(5_000L, again.syncedChangedAt)

        // A phone whose clock is behind still makes a change newer than what it took from the server.
        now = 100
        again.setSort(NoteSort.CREATED)
        assertEquals(5_001L, again.syncedChangedAt)

        again.applySynced(mapOf("textSize" to "HUGE"), changedAt = 6_000)
        assertEquals(TextSize.SMALL, again.textSize.value)
    }

    @Test
    fun settingsFromANewerVersionAreSentBack() {
        Settings(context) { now }.applySynced(mapOf("theme" to "DARK", "newChoice" to "A", "newSwitch" to true), changedAt = 5_000)

        val again = Settings(context) { now }
        again.setThemeMode(ThemeMode.LIGHT)
        assertEquals("LIGHT", again.syncedValues()["theme"])
        assertEquals("A", again.syncedValues()["newChoice"])
        assertEquals(true, again.syncedValues()["newSwitch"])

        again.applySynced(mapOf("newChoice" to "B"), changedAt = 6_000)
        assertEquals("B", again.syncedValues()["newChoice"])
        assertEquals(false, "newSwitch" in again.syncedValues())
    }

    @Test
    fun aSettingKeptByAnOlderVersionIsTakenAfterUpdating() {
        context.getSharedPreferences("settings", Context.MODE_PRIVATE).edit()
            .putString("unknown_synced", """{"textSize":"LARGE","newChoice":"A"}""")
            .putLong("synced_changed_at", 5_000)
            .commit()

        val settings = Settings(context) { now }
        assertEquals(TextSize.LARGE, settings.textSize.value)
        assertEquals("LARGE", settings.syncedValues()["textSize"])
        assertEquals("A", settings.syncedValues()["newChoice"])
        assertEquals(5_000L, settings.syncedChangedAt)
    }
}
