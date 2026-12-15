package com.aungheinmin.notes.data

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** How a note's date reads in lists: a time today, then "Yesterday", a weekday for the past week, then a date. */
sealed interface NoteDate {
    data class Time(val time: LocalTime) : NoteDate
    data object Yesterday : NoteDate
    data class Weekday(val day: DayOfWeek) : NoteDate
    data class Date(val date: LocalDate) : NoteDate
}

fun noteDate(millis: Long, now: Long, zone: ZoneId): NoteDate {
    val at = Instant.ofEpochMilli(millis).atZone(zone)
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val day = at.toLocalDate()
    return when {
        day == today -> NoteDate.Time(at.toLocalTime())
        day == today.minusDays(1) -> NoteDate.Yesterday
        day.isAfter(today.minusDays(7)) && day.isBefore(today) -> NoteDate.Weekday(day.dayOfWeek)
        else -> NoteDate.Date(day)
    }
}
