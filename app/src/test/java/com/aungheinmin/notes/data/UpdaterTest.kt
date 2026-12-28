package com.aungheinmin.notes.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
// SDK 35+ needs JDK 21 under Robolectric; CI runs JDK 17.
@Config(sdk = [34])
class UpdaterTest {
    private var latest: () -> String = { release(versionCode = 60) }
    private val updater = Updater(
        ApplicationProvider.getApplicationContext<Context>(),
        CoroutineScope(Dispatchers.Unconfined),
        versionCode = 59,
        fetchLatest = { latest() },
    )

    private fun release(versionCode: Int, url: String = "https://example.com/a.apk") =
        """{"version":"0.12.0","versionCode":$versionCode,"url":"$url","sha256":"ab"}"""

    @Test
    fun offersOnlyANewerRelease() = runBlocking {
        assertTrue(updater.check())
        assertEquals(AppUpdate("0.12.0", 60, "https://example.com/a.apk", "ab"), updater.available.value)

        latest = { release(versionCode = 59) }
        assertFalse(updater.check())
        assertNull(updater.available.value)

        latest = { release(versionCode = 58) }
        assertFalse(updater.check())
    }

    @Test
    fun aFailedCheckKeepsWhatWasFound() = runBlocking {
        updater.check()
        latest = { throw IOException("offline") }

        updater.checkQuietly()

        assertEquals("0.12.0", updater.available.value?.version)
    }

    @Test
    fun anUnexpectedFileIsAnIOException() {
        assertThrows(IOException::class.java) { parseUpdate("Not Found") }
        assertThrows(IOException::class.java) { parseUpdate("""{"version":"0.12.0"}""") }
    }

    @Test
    fun installingWithNothingNewerDoesNothing() {
        latest = { release(versionCode = 59) }

        updater.install()

        assertEquals(UpdateState.Idle, updater.state.value)
    }

    @Test
    fun installingFailsWhenTheReleaseCantBeRead() {
        latest = { throw IOException("offline") }

        updater.install()
        assertEquals(UpdateState.Failed, updater.state.value)

        updater.stateShown()
        assertEquals(UpdateState.Idle, updater.state.value)
    }

    @Test
    fun ignoresTheResultOfAnotherSession() {
        updater.onStatus(
            Intent().putExtra(PackageInstaller.EXTRA_SESSION_ID, 7)
                .putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE),
        )

        assertEquals(UpdateState.Idle, updater.state.value)
    }

    @Test
    fun copiesWithProgressAndHash() {
        val bytes = ByteArray(200_000) { it.toByte() }
        val output = ByteArrayOutputStream()
        val percents = mutableListOf<Int>()

        copyWithSha256(ByteArrayInputStream(bytes), output, bytes.size.toLong()) { percents += it }

        assertArrayEquals(bytes, output.toByteArray())
        assertEquals(100, percents.last())
        assertEquals(percents.sorted().distinct(), percents)
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            copyWithSha256(ByteArrayInputStream("abc".toByteArray()), ByteArrayOutputStream(), -1) {},
        )
    }
}
