package com.aungheinmin.notes.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException

enum class SyncStatus { IDLE, SYNCING, SYNCED, FAILED }

/**
 * Runs server syncs one at a time; a trigger while one is running is dropped. A sync the person can see retries a
 * network error, timeout or server error at most [retryDelays].size times, then shows [SyncStatus.FAILED]. Retry
 * and the sync on leaving the app make a single attempt. Does nothing without a session [token].
 */
class SyncController(
    private val scope: CoroutineScope,
    private val token: () -> String?,
    private val onUnauthorized: (String) -> Unit,
    private val retryDelays: List<Long> = RETRY_DELAYS,
    private val syncedFor: Long = SYNCED_SHOWN_MS,
    private val run: suspend (String) -> Unit,
) {
    private val _status = MutableStateFlow(SyncStatus.IDLE)
    val status: StateFlow<SyncStatus> = _status.asStateFlow()

    @Volatile
    private var job: Job? = null
    private var flash: Job? = null

    val canSync: Boolean get() = token() != null

    /** Opening the app or pulling a list down. */
    fun sync(): Job? = start(retries = true, visible = true)

    /** The Retry button after "Couldn't sync": exactly one more attempt. */
    fun retry(): Job? = start(retries = false, visible = true)

    /** Leaving the app: one attempt, and nothing shows whatever happens. */
    fun syncInBackground(): Job? = start(retries = false, visible = false)

    /** Stops any sync and clears what shows, for signing out. */
    suspend fun stop() {
        job?.cancelAndJoin()
        flash?.cancel()
        _status.value = SyncStatus.IDLE
    }

    @Synchronized
    private fun start(retries: Boolean, visible: Boolean): Job? {
        val t = token() ?: return null
        // Asks the job itself: one cancelled before it began never runs its body, so it couldn't clear a flag.
        if (job?.isCompleted == false) return null
        flash?.cancel()
        if (visible) _status.value = SyncStatus.SYNCING
        val launched = scope.launch {
            val outcome = attempt(t, if (retries) retryDelays else emptyList())
            if (visible) show(outcome)
        }
        job = launched
        return launched
    }

    private enum class Outcome { DONE, FAILED, SIGNED_OUT }

    private suspend fun attempt(token: String, delays: List<Long>): Outcome {
        var tries = 0
        while (true) {
            val retryable = try {
                run(token)
                return Outcome.DONE
            } catch (e: CancellationException) {
                throw e
            } catch (e: AuthApiException) {
                if (e.status == 401) {
                    onUnauthorized(token)
                    return Outcome.SIGNED_OUT
                }
                e.status >= 500
            } catch (e: IOException) {
                true
            } catch (e: Exception) {
                false
            }
            if (!retryable || tries >= delays.size) return Outcome.FAILED
            delay(delays[tries++])
        }
    }

    private fun show(outcome: Outcome) {
        when (outcome) {
            Outcome.DONE -> {
                _status.value = SyncStatus.SYNCED
                flash = scope.launch {
                    delay(syncedFor)
                    _status.update { if (it == SyncStatus.SYNCED) SyncStatus.IDLE else it }
                }
            }
            Outcome.FAILED -> _status.value = SyncStatus.FAILED
            Outcome.SIGNED_OUT -> _status.value = SyncStatus.IDLE
        }
    }

    companion object {
        val RETRY_DELAYS = listOf(2_000L, 5_000L)
        const val SYNCED_SHOWN_MS = 2_000L
    }
}
