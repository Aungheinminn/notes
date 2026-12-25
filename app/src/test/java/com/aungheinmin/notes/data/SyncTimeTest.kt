package com.aungheinmin.notes.data

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class SyncTimeTest {
    private val zone = ZoneId.of("Asia/Yangon")
    private val now = at(2026, 12, 25, 15, 40)

    private fun at(year: Int, month: Int, day: Int, hour: Int, minute: Int) =
        ZonedDateTime.of(year, month, day, hour, minute, 0, 0, zone).toInstant().toEpochMilli()

    @Test
    fun readsLikeTheSettingsLine() {
        assertEquals(SyncAgo.JustNow, syncAgo(now - 30_000, now, zone))
        assertEquals(SyncAgo.Minutes(5), syncAgo(now - 5 * 60_000, now, zone))
        assertEquals(SyncAgo.Minutes(59), syncAgo(now - 59 * 60_000 - 59_000, now, zone))
        val morning = at(2026, 12, 25, 9, 5)
        assertEquals(SyncAgo.Today(morning), syncAgo(morning, now, zone))
        val yesterday = at(2026, 12, 24, 23, 59)
        assertEquals(SyncAgo.Yesterday(yesterday), syncAgo(yesterday, now, zone))
        val older = at(2026, 12, 17, 15, 40)
        assertEquals(SyncAgo.Earlier(older, sameYear = true), syncAgo(older, now, zone))
        val lastYear = at(2025, 12, 17, 15, 40)
        assertEquals(SyncAgo.Earlier(lastYear, sameYear = false), syncAgo(lastYear, now, zone))
    }
}
