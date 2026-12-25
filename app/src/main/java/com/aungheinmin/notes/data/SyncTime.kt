package com.aungheinmin.notes.data

import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.TimeUnit

/** How "Last synced" reads: "just now", minutes within the hour, then today, yesterday or a date, with the time. */
sealed interface SyncAgo {
    data object JustNow : SyncAgo
    data class Minutes(val minutes: Int) : SyncAgo
    data class Today(val at: Long) : SyncAgo
    data class Yesterday(val at: Long) : SyncAgo
    data class Earlier(val at: Long, val sameYear: Boolean) : SyncAgo
}

fun syncAgo(at: Long, now: Long, zone: ZoneId): SyncAgo {
    val ago = now - at
    if (ago < TimeUnit.MINUTES.toMillis(1)) return SyncAgo.JustNow
    if (ago < TimeUnit.HOURS.toMillis(1)) return SyncAgo.Minutes(TimeUnit.MILLISECONDS.toMinutes(ago).toInt())
    val day = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    return when (day) {
        today -> SyncAgo.Today(at)
        today.minusDays(1) -> SyncAgo.Yesterday(at)
        else -> SyncAgo.Earlier(at, day.year == today.year)
    }
}
