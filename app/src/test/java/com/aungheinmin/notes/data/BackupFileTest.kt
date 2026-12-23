package com.aungheinmin.notes.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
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
    fun theOldSingleFileStillReads() {
        assertEquals(backup, Backup.parse(backup.toJson().replace("\"format\":2", "\"format\":1")))
    }

    @Test
    fun theTwoPartsJoinBackIntoTheWhole() {
        val open = backup.withoutLocked()
        val locked = backup.onlyLocked()

        assertEquals(listOf("n1"), open.notes.map { it.uid })
        assertEquals(listOf(DEFAULT_FOLDER_UID), locked.folders.map { it.uid })
        assertTrue(open.joinedWith(locked).hasSameContent(backup))
    }

    @Test
    fun aNoteInBothPartsKeepsItsLaterCopy() {
        val plain = backup.notes[1].copy(body = "Plain", locked = false, changedAt = 10)
        val open = backup.copy(notes = listOf(plain))

        assertEquals(listOf(plain), open.joinedWith(backup.onlyLocked()).notes)
    }

    @Test
    fun aNewerFormatIsRefused() {
        val newer = backup.toJson().replace("\"format\":${Backup.FORMAT}", "\"format\":${Backup.FORMAT + 1}")
        assertThrows(BackupFormatException::class.java) { Backup.parse(newer) }
    }

    @Test
    fun somethingElseIsRefused() {
        assertThrows(BackupFormatException::class.java) { Backup.decode("not gzip".toByteArray()) }
        assertThrows(BackupFormatException::class.java) { Backup.parse("""{"format":1}""") }
    }
}
