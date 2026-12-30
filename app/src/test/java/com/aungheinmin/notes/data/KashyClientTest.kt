package com.aungheinmin.notes.data

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Answers with the columns Kashy's own provider has. */
class FakeExpensesProvider : ContentProvider() {
    val calls = mutableListOf<String>()
    var error: RuntimeException? = null

    override fun onCreate() = true
    override fun getType(uri: Uri): String? = null

    private fun called(what: String, uri: Uri, values: ContentValues? = null) {
        error?.let { throw it }
        val given = values?.keySet()?.sorted()?.joinToString { "$it=${values?.get(it)}" }
        calls += listOfNotNull(what, uri.toString().substringAfter("expenses/"), given).joinToString(" ")
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
        called("query", uri)
        return if (uri.pathSegments.single() == "wallets") {
            MatrixCursor(arrayOf("uid", "name", "emoji", "currency", "selected")).apply {
                addRow(arrayOf<Any>("default", "Cash", "💵", "MMK", 0))
                addRow(arrayOf<Any>("usd", "Dollars", "", "USD", 1))
            }
        } else {
            MatrixCursor(arrayOf("uid", "name", "amount", "walletUid", "timestamp")).apply {
                addRow(arrayOf<Any>("e1", "Bus", 4_000_000L, "default", 1_000L))
            }
        }
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri {
        called("insert", uri, values)
        return Uri.withAppendedPath(uri, values!!.getAsString("uid"))
    }

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int {
        called("update", uri, values)
        return if (uri.lastPathSegment == "gone") 0 else 1
    }

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int {
        called("delete", uri)
        return if (uri.lastPathSegment == "gone") 0 else 1
    }
}

@RunWith(RobolectricTestRunner::class)
// SDK 35+ needs JDK 21 under Robolectric; CI runs JDK 17.
@Config(sdk = [34])
class KashyClientTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var provider: FakeExpensesProvider
    private val client = KashyClient(context, debug = false, findKashy = { true })

    @Before
    fun open() {
        provider = Robolectric.setupContentProvider(FakeExpensesProvider::class.java, KashyClient.AUTHORITY)
    }

    @Test
    fun paymentsAndKyatWalletsAreRead() = runBlocking {
        assertEquals(listOf(Payment("e1", "Bus", 4_000_000, "default", 1_000)), client.payments("n 1"))
        assertEquals("query entries?noteUid=n%201", provider.calls.single())
        assertEquals(listOf(KashyWallet("default", "Cash", "💵", selected = false)), client.wallets())
    }

    @Test
    fun writesUseTheAgreedAddressesAndNames() = runBlocking {
        client.add(Payment("e2", "Food", 100, "default", 5), "n", "Trip")
        assertTrue(client.update("e2", amount = 200, name = null, walletUid = null))
        assertFalse(client.update("gone", amount = null, name = "Lunch", walletUid = "w"))
        assertTrue(client.delete("e2"))
        assertFalse(client.delete("gone"))
        client.setNoteTitle("n", "")
        assertEquals(
            listOf(
                "insert entries amount=100, name=Food, noteTitle=Trip, noteUid=n, timestamp=5, uid=e2, walletUid=default",
                "update entries/e2 amount=200",
                "update entries/gone name=Lunch, walletUid=w",
                "delete entries/e2",
                "delete entries/gone",
                "update notes/n noteTitle=",
            ),
            provider.calls,
        )
    }

    @Test
    fun aRefusalIsAKashyException() = runBlocking {
        for (error in listOf(SecurityException("No"), IllegalArgumentException("No such kyat wallet"))) {
            provider.error = error
            assertTrue(runCatching { client.payments("n") }.exceptionOrNull() is KashyException)
            assertTrue(runCatching { client.delete("e1") }.exceptionOrNull() is KashyException)
        }
    }

    @Test
    fun withoutKashyNothingIsAsked() = runBlocking {
        val missing = KashyClient(context, debug = false, findKashy = { false })
        assertFalse(missing.isInstalled())
        assertTrue(runCatching { missing.payments("n") }.exceptionOrNull() is KashyException)
        assertTrue(provider.calls.isEmpty())
    }

    @Test
    fun thePublicDebugCertificateCountsOnlyInDebugBuildsAndBeforeAndroid9() {
        assertEquals(listOf(KASHY_RELEASE_CERTIFICATE), kashyCertificates(28, debug = false))
        assertTrue(KASHY_DEBUG_CERTIFICATE in kashyCertificates(27, debug = false))
        assertTrue(KASHY_DEBUG_CERTIFICATE in kashyCertificates(35, debug = true))
    }
}
