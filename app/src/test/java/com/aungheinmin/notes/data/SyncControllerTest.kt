package com.aungheinmin.notes.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException

class SyncControllerTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var token: String? = "session"
    private val unauthorized = mutableListOf<String>()
    private var attempts = 0
    private val statuses = mutableListOf<SyncStatus>()

    private fun controller(failures: (Int) -> Exception?) = SyncController(
        scope = scope,
        token = { token },
        onUnauthorized = { unauthorized += it },
        retryDelays = listOf(1, 1),
        syncedFor = 50,
    ) {
        attempts++
        failures(attempts)?.let { throw it }
    }

    @After
    fun stop() {
        scope.cancel()
    }

    @Test
    fun retriesWaitAboutTwoThenFiveSeconds() {
        assertEquals(listOf(2_000L, 5_000L), SyncController.RETRY_DELAYS)
    }

    @Test
    fun networkErrorsAndTimeoutsRetryTwiceThenStop() = runBlocking<Unit> {
        val sync = controller { if (it == 2) SocketTimeoutException() else IOException("offline") }
        sync.sync()!!.join()
        assertEquals(3, attempts)
        assertEquals(SyncStatus.FAILED, sync.status.value)
    }

    @Test
    fun aRetryThatWorksShowsSyncedThenNothing() = runBlocking<Unit> {
        val sync = controller { if (it == 1) IOException("offline") else null }
        sync.sync()!!.join()
        assertEquals(2, attempts)
        assertEquals(SyncStatus.SYNCED, sync.status.value)
        withTimeout(2_000) { sync.status.first { it == SyncStatus.IDLE } }
    }

    @Test
    fun serverErrorsRetry() = runBlocking<Unit> {
        val sync = controller { AuthApiException(503, null) }
        sync.sync()!!.join()
        assertEquals(3, attempts)
        assertEquals(SyncStatus.FAILED, sync.status.value)
    }

    @Test
    fun clientErrorsNeverRetry() = runBlocking<Unit> {
        val sync = controller { AuthApiException(413, "payload_too_large") }
        sync.sync()!!.join()
        assertEquals(1, attempts)
        assertEquals(SyncStatus.FAILED, sync.status.value)
    }

    @Test
    fun anUnexpectedReplyIsNotRetried() = runBlocking<Unit> {
        val sync = controller { SyncFormatException("bad") }
        sync.sync()!!.join()
        assertEquals(1, attempts)
        assertEquals(SyncStatus.FAILED, sync.status.value)
    }

    @Test
    fun unauthorizedSignsOutWithoutRetrying() = runBlocking<Unit> {
        val sync = controller { AuthApiException(401, "unauthorized") }
        sync.sync()!!.join()
        assertEquals(1, attempts)
        assertEquals(listOf("session"), unauthorized)
        assertEquals(SyncStatus.IDLE, sync.status.value)
    }

    @Test
    fun retryMakesExactlyOneAttempt() = runBlocking<Unit> {
        val sync = controller { IOException("offline") }
        sync.sync()!!.join()
        attempts = 0
        sync.retry()!!.join()
        assertEquals(1, attempts)
        assertEquals(SyncStatus.FAILED, sync.status.value)
    }

    @Test
    fun theSyncOnLeavingMakesOneAttemptAndShowsNothing() = runBlocking<Unit> {
        val sync = controller { IOException("offline") }
        val seen = scope.launch(Dispatchers.Unconfined) { sync.status.collect { statuses += it } }
        sync.syncInBackground()!!.join()
        assertEquals(1, attempts)
        assertEquals(SyncStatus.IDLE, sync.status.value)
        seen.cancel()
        assertTrue(statuses.all { it == SyncStatus.IDLE })
    }

    @Test
    fun triggersDuringASyncAreDropped() = runBlocking<Unit> {
        val gate = CompletableDeferred<Unit>()
        var runs = 0
        val sync = SyncController(scope, { token }, { unauthorized += it }, listOf(1, 1), 50) {
            runs++
            gate.await()
        }
        val first = sync.sync()
        assertNotNull(first)
        assertNull(sync.sync())
        assertNull(sync.retry())
        assertNull(sync.syncInBackground())
        gate.complete(Unit)
        first!!.join()
        assertEquals(1, runs)
        sync.sync()!!.join()
        assertEquals(2, runs)
    }

    @Test
    fun nothingRunsWithoutASession() = runBlocking<Unit> {
        token = null
        val sync = controller { null }
        assertNull(sync.sync())
        assertNull(sync.syncInBackground())
        assertEquals(0, attempts)
        assertEquals(SyncStatus.IDLE, sync.status.value)
    }

    @Test
    fun stoppingEndsTheSyncAndClearsWhatShows() = runBlocking<Unit> {
        val gate = CompletableDeferred<Unit>()
        val sync = SyncController(scope, { token }, { }, listOf(1, 1), 50) { gate.await() }
        val job = sync.sync()!!
        assertEquals(SyncStatus.SYNCING, sync.status.value)
        sync.stop()
        assertTrue(job.isCancelled)
        assertEquals(SyncStatus.IDLE, sync.status.value)
        assertNotNull(sync.sync())
    }

    @Test
    fun stoppingASyncThatHasNotBegunLeavesTheNextOneFree() = runBlocking<Unit> {
        var runs = 0
        // On runBlocking's own thread the sync can't begin until this test suspends, so stop() always gets there first.
        val sync = SyncController(this, { token }, { }, listOf(1, 1), 50) { runs++ }
        sync.sync()
        sync.stop()
        assertEquals(0, runs)
        sync.sync()!!.join()
        assertEquals(1, runs)
    }
}
