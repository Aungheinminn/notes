package com.aungheinmin.notes.data

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneOffset
import java.util.concurrent.TimeUnit

class NoteDateTest {
    private val zone = ZoneOffset.UTC
    // Wednesday 2026-12-16 10:00 UTC
    private val now = LocalDateTime.of(2026, 12, 16, 10, 0).toInstant(zone).toEpochMilli()

    private fun at(date: LocalDateTime) = date.toInstant(zone).toEpochMilli()

    @Test
    fun earlierTodayShowsTheTime() {
        assertEquals(NoteDate.Time(LocalTime.of(0, 5)), noteDate(at(LocalDateTime.of(2026, 12, 16, 0, 5)), now, zone))
    }

    @Test
    fun theDayBeforeIsYesterday() {
        assertEquals(NoteDate.Yesterday, noteDate(at(LocalDateTime.of(2026, 12, 15, 23, 59)), now, zone))
    }

    @Test
    fun theRestOfTheWeekShowsTheWeekday() {
        assertEquals(NoteDate.Weekday(DayOfWeek.THURSDAY), noteDate(at(LocalDateTime.of(2026, 12, 10, 12, 0)), now, zone))
    }

    @Test
    fun aWeekAgoAndOlderShowsTheDate() {
        assertEquals(NoteDate.Date(LocalDate.of(2026, 12, 9)), noteDate(at(LocalDateTime.of(2026, 12, 9, 12, 0)), now, zone))
    }

    @Test
    fun daysLeftCountsTheLastPartialDayAsOne() {
        val day = TimeUnit.DAYS.toMillis(1)
        assertEquals(30, daysUntilPurge(deletedAt = 0, now = 0))
        assertEquals(30, daysUntilPurge(deletedAt = 0, now = day / 2))
        assertEquals(29, daysUntilPurge(deletedAt = 0, now = day))
        assertEquals(1, daysUntilPurge(deletedAt = 0, now = 30 * day - 1))
        assertEquals(0, daysUntilPurge(deletedAt = 0, now = 31 * day))
    }
}
