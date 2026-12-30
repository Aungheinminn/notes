package com.aungheinmin.notes.data

import android.content.ContentProviderClient
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.RemoteException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.withContext
import java.security.MessageDigest

/** Kashy couldn't be reached or turned a request down; nothing is known to have been saved. */
class KashyException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** What Notenest needs of Kashy, the money app that keeps every payment. Every call may throw [KashyException]. */
interface KashyApi {
    /** Whether a Kashy that knows notes is on this phone. An older one counts as missing. Never throws. */
    suspend fun isInstalled(): Boolean

    /** Only the wallets in kyat. */
    suspend fun wallets(): List<KashyWallet>
    suspend fun payments(noteUid: String): List<Payment>

    /** Saving the same [Payment.uid] again updates it, so a save whose answer was lost can safely be repeated. */
    suspend fun add(payment: Payment, noteUid: String, noteTitle: String)

    /** Null leaves a value as it is. False when the payment is no longer there. */
    suspend fun update(uid: String, amount: Long?, name: String?, walletUid: String?): Boolean

    /** Moves it to Kashy's Recently deleted. False when it is no longer there. */
    suspend fun delete(uid: String): Boolean

    /** Empty takes the note's name off its payments. */
    suspend fun setNoteTitle(noteUid: String, title: String)

    /** Emits once it is listening, and then whenever Kashy says its entries changed. */
    fun changes(): Flow<Unit>
}

/**
 * Talks to Kashy's content provider, its `ExpensesProvider`; a change to either side has to be made to both. The provider is only trusted when its package carries Kashy's certificate, and is
 * held through an unstable reference, since with a stable one Android kills this app too when Kashy's process dies.
 */
class KashyClient(
    private val context: Context,
    debug: Boolean,
    private val findKashy: () -> Boolean = { hasKashy(context, debug) },
) : KashyApi {
    override suspend fun isInstalled(): Boolean = withContext(Dispatchers.IO) { findKashy() }

    override suspend fun wallets(): List<KashyWallet> =
        read(WALLETS) { c ->
            val wallet = KashyWallet(c.text("uid"), c.text("name"), c.text("emoji"), selected = c.number("selected") != 0L)
            wallet.takeIf { c.text("currency") == CURRENCY }
        }.filterNotNull()

    override suspend fun payments(noteUid: String): List<Payment> =
        read(ENTRIES.buildUpon().appendQueryParameter("noteUid", noteUid).build()) { c ->
            Payment(c.text("uid"), c.text("name"), c.number("amount"), c.text("walletUid"), c.number("timestamp"))
        }

    override suspend fun add(payment: Payment, noteUid: String, noteTitle: String) {
        val values = ContentValues().apply {
            put("uid", payment.uid)
            put("amount", payment.amount)
            put("name", payment.name)
            put("noteUid", noteUid)
            put("noteTitle", noteTitle)
            put("walletUid", payment.walletUid)
            put("timestamp", payment.timestamp)
        }
        call { it.insert(ENTRIES, values) ?: throw KashyException("Kashy saved nothing") }
    }

    override suspend fun update(uid: String, amount: Long?, name: String?, walletUid: String?): Boolean {
        val values = ContentValues().apply {
            amount?.let { put("amount", it) }
            name?.let { put("name", it) }
            walletUid?.let { put("walletUid", it) }
        }
        return call { it.update(Uri.withAppendedPath(ENTRIES, Uri.encode(uid)), values, null, null) } > 0
    }

    override suspend fun delete(uid: String): Boolean =
        call { it.delete(Uri.withAppendedPath(ENTRIES, Uri.encode(uid)), null, null) } > 0

    override suspend fun setNoteTitle(noteUid: String, title: String) {
        val values = ContentValues().apply { put("noteTitle", title) }
        call { it.update(Uri.withAppendedPath(NOTES, Uri.encode(noteUid)), values, null, null) }
    }

    override fun changes(): Flow<Unit> = callbackFlow {
        val observer = object : ContentObserver(null) {
            override fun onChange(selfChange: Boolean) {
                trySend(Unit)
            }
        }
        val listening = try {
            context.contentResolver.registerContentObserver(ENTRIES, true, observer)
            true
        } catch (e: SecurityException) {
            // Kashy was uninstalled just now. The next read finds that out.
            false
        }
        trySend(Unit)
        awaitClose { if (listening) context.contentResolver.unregisterContentObserver(observer) }
    }.buffer(Channel.CONFLATED)

    private suspend fun <T> read(uri: Uri, row: (Cursor) -> T): List<T> = call { client ->
        val cursor = client.query(uri, null, null, null, null) ?: throw KashyException("Kashy gave no answer")
        cursor.use { c -> buildList<T> { while (c.moveToNext()) add(row(c)) } }
    }

    private suspend fun <T> call(block: (ContentProviderClient) -> T): T = withContext(Dispatchers.IO) {
        if (!findKashy()) throw KashyException("Kashy isn't installed")
        try {
            val client = context.contentResolver.acquireUnstableContentProviderClient(AUTHORITY)
                ?: throw KashyException("Kashy didn't start")
            client.use(block)
        } catch (e: RemoteException) {
            throw KashyException("Kashy stopped", e)
        } catch (e: RuntimeException) {
            // The provider's own refusals (SecurityException, IllegalArgumentException) arrive as themselves.
            throw KashyException("Kashy refused: ${e.message}", e)
        }
    }

    private fun Cursor.text(name: String): String = getString(getColumnIndexOrThrow(name)).orEmpty()
    private fun Cursor.number(name: String): Long = getLong(getColumnIndexOrThrow(name))

    companion object {
        const val PACKAGE = "com.aungheinmin.kashy"
        const val AUTHORITY = "com.aungheinmin.kashy.expenses"
        const val DOWNLOAD_URL = "https://github.com/Aungheinminn/Kashy/releases/latest"
        private const val CURRENCY = "MMK"
        private val WALLETS: Uri = Uri.parse("content://$AUTHORITY/wallets")
        private val ENTRIES: Uri = Uri.parse("content://$AUTHORITY/entries")
        private val NOTES: Uri = Uri.parse("content://$AUTHORITY/notes")
    }
}

internal const val KASHY_RELEASE_CERTIFICATE = "ca798f91389412409715cf0f50f4356c73fca0b46d587df7c82101d2a42c3669"
internal const val KASHY_DEBUG_CERTIFICATE = "5211274cebf9391b2954272db6c1885dcaac1034e30d81d1e57245defd07c2e1"

/**
 * The SHA-256 of the certificates Kashy may carry. Its releases moved from a debug key that is public to a private one
 * by key rotation, which Android 8 doesn't know, so there a genuine Kashy still shows the public key.
 */
internal fun kashyCertificates(sdk: Int, debug: Boolean): List<String> =
    if (debug || sdk < Build.VERSION_CODES.P) listOf(KASHY_RELEASE_CERTIFICATE, KASHY_DEBUG_CERTIFICATE) else listOf(KASHY_RELEASE_CERTIFICATE)

private fun hasKashy(context: Context, debug: Boolean): Boolean {
    val packages = context.packageManager
    val provider = packages.resolveContentProvider(KashyClient.AUTHORITY, 0) ?: return false
    return provider.packageName == KashyClient.PACKAGE &&
        kashyCertificates(Build.VERSION.SDK_INT, debug).any { packages.isSignedWith(KashyClient.PACKAGE, it) }
}

private fun PackageManager.isSignedWith(packageName: String, certificate: String): Boolean = try {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        val bytes = certificate.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        hasSigningCertificate(packageName, bytes, PackageManager.CERT_INPUT_SHA256)
    } else {
        @Suppress("DEPRECATION", "PackageManagerGetSignatures")
        val signatures = getPackageInfo(packageName, PackageManager.GET_SIGNATURES).signatures
        signatures?.singleOrNull()?.let { sha256(it.toByteArray()) } == certificate
    }
} catch (e: PackageManager.NameNotFoundException) {
    false
}

private fun sha256(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
