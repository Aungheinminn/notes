package com.aungheinmin.notes.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
// SDK 35+ needs JDK 21 under Robolectric; CI runs JDK 17.
@Config(sdk = [34])
class BackupFileTest {
    private val backup = Backup(
        exportedAt = 5_000,
        vaultKeyId = "abc",
        folders = listOf(BackupFolder(DEFAULT_FOLDER_UID, "Notes"), BackupFolder("f1", "Work")),
        labels = listOf(BackupLabel("l1", "Home")),
        notes = listOf(
            BackupNote("n1", "f1", "Plan\nmore", """{"blocks":[]}""", 1, 2, 3, pinned = true, color = 4, locked = false, deletedAt = null, labels = listOf("l1")),
            BackupNote("n2", DEFAULT_FOLDER_UID, "sealed1:x.y", null, 1, 2, 9, pinned = false, color = 0, locked = true, deletedAt = 8, labels = emptyList()),
        ),
    )

    @Test
    fun everythingComesBackFromTheFile() {
        assertEquals(backup, Backup.decode(backup.encode()))
    }

    @Test
    fun aNewerFormatIsRefused() {
        val newer = backup.toJson().replace("\"format\":1", "\"format\":2")
        assertThrows(BackupFormatException::class.java) { Backup.parse(newer) }
    }

    @Test
    fun somethingElseIsRefused() {
        assertThrows(BackupFormatException::class.java) { Backup.decode("not gzip".toByteArray()) }
        assertThrows(BackupFormatException::class.java) { Backup.parse("""{"format":1}""") }
    }
}
