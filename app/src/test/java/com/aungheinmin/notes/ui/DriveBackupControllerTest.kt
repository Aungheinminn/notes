package com.aungheinmin.notes.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.aungheinmin.notes.data.AccountState
import com.aungheinmin.notes.data.DEFAULT_FOLDER_ID
import com.aungheinmin.notes.data.DriveClient
import com.aungheinmin.notes.data.DriveFiles
import com.aungheinmin.notes.data.DriveSync
import com.aungheinmin.notes.data.DriveTree
import com.aungheinmin.notes.data.FakeDrive
import com.aungheinmin.notes.data.FakeDriveTree
import com.aungheinmin.notes.data.RestoreMode
import com.aungheinmin.notes.data.TestPhone
import com.aungheinmin.notes.data.testVault
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
// SDK 35+ needs JDK 21 under Robolectric; CI runs JDK 17.
@Config(sdk = [34])
class DriveBackupControllerTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val vault = testVault(emptyPrefs("vault-controller"))
    private val prefs = emptyPrefs("drive-controller")
    private val phone = TestPhone(context, "controller.db".also { context.deleteDatabase(it) }, vault)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val account = MutableStateFlow<AccountState>(AccountState.SignedOut)
    private val drive = FakeClient()
    private val tokens = mutableListOf<String>()
    private val controller by lazy {
        DriveBackupController(DriveSync(phone.backups, vault, prefs), vault, account, scope) { token ->
            tokens += token
            drive
        }
    }

    private class FakeClient(val files: FakeDrive = FakeDrive()) : DriveClient, DriveFiles by files, DriveTree by FakeDriveTree() {
        val uploading = CompletableDeferred<Unit>()
        var gate: CompletableDeferred<Unit>? = null

        override suspend fun replace(name: String, bytes: ByteArray, mimeType: String) {
            uploading.complete(Unit)
            gate?.await()
            files.replace(name, bytes, mimeType)
        }
    }

    private fun emptyPrefs(name: String) =
        context.getSharedPreferences(name, Context.MODE_PRIVATE).also { it.edit().clear().commit() }

    private fun signedIn(email: String) = AccountState.SignedIn(null, email, null)

    private suspend fun awaitState(matches: (DriveUiState) -> Boolean) = withTimeout(10_000) { controller.state.first(matches) }

    @After
    fun close() {
        scope.cancel()
        phone.database.close()
        context.deleteDatabase(phone.name)
    }

    @Test
    fun nothingStartsWhileSignedOut() {
        vault.savePin("1234")
        for (state in listOf(AccountState.SignedOut, AccountState.SigningIn)) {
            account.value = state

            controller.backUp("token")
            controller.backUpLocked("token")
            controller.restore("token", RestoreMode.REPLACE)
            controller.setToken("token")
            controller.createRecoveryKey(vault.keys())
            controller.recoveryKeySaved()
            controller.chooseRestore()
            controller.confirmNewRecoveryKey()

            assertEquals(DriveUiState(), controller.state.value)
        }
        assertTrue(tokens.isEmpty())
    }

    @Test
    fun startingSignedOutClearsTimesLeftBehind() {
        prefs.edit().putLong("last_backup", 5).putLong("last_sync", 5).commit()

        assertEquals(DriveUiState(), controller.state.value)

        assertTrue(prefs.all.isEmpty())
    }

    @Test
    fun signingOutForgetsTheAccountButKeepsNotesAndVault() = runBlocking {
        vault.savePin("1234")
        phone.repository.createNote(DEFAULT_FOLDER_ID, "Groceries")
        val keyId = vault.keyId
        account.value = signedIn("ada@example.com")
        controller.backUp("ada-token")
        awaitState { it.lastBackupAt != null }
        assertEquals(setOf("last_backup", "last_sync", "seen"), prefs.all.keys)
        controller.chooseRestore()
        assertEquals(DrivePrompt.ChooseRestore, controller.state.value.prompt)

        account.value = AccountState.SignedOut

        assertEquals(DriveUiState(), controller.state.value)
        // Only which versions of its notes this phone had shared, so it knows its own old text again after signing in.
        val note = phone.database.backupDao().notes().single()
        assertEquals(mapOf("known" to """{"${note.uid}":${note.changedAt}}"""), prefs.all)
        assertNotNull(keyId)
        assertEquals(keyId, vault.keyId)
        assertEquals(1, phone.notes().size)

        account.value = signedIn("grace@example.com")
        controller.createRecoveryKey(vault.keys())
        assertEquals(DriveUiState(), controller.state.value)
        assertEquals(listOf("ada-token"), tokens)
    }

    @Test
    fun signingOutStopsARunningBackup() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        drive.gate = gate
        account.value = signedIn("ada@example.com")
        controller.backUp("ada-token")
        withTimeout(10_000) { drive.uploading.await() }
        assertTrue(controller.state.value.busy)

        account.value = AccountState.SignedOut
        gate.complete(Unit)

        assertEquals(DriveUiState(), controller.state.value)
        assertTrue(prefs.all.isEmpty())
        assertTrue(drive.files.files.isEmpty())
    }
}
