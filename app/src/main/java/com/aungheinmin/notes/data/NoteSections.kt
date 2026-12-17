package com.aungheinmin.notes.data

import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId

sealed interface SectionLabel {
    data object Pinned : SectionLabel
    /** Everything that isn't pinned, when notes aren't grouped by date. */
    data object Notes : SectionLabel
    data object Today : SectionLabel
    data object Yesterday : SectionLabel
    data object Previous7Days : SectionLabel
    data object Previous30Days : SectionLabel
    data class Month(val month: YearMonth) : SectionLabel
    data class Year(val year: Int) : SectionLabel
}

data class NoteSection(val label: SectionLabel, val notes: List<Note>)

/** The date a note is sorted, grouped and labelled by. */
fun Note.sortTime(sort: NoteSort): Long = if (sort == NoteSort.CREATED) createdAt else updatedAt

fun arrangeNotes(notes: List<Note>, sort: NoteSort, groupByDate: Boolean, now: Long, zone: ZoneId): List<NoteSection> {
    val sorted = when (sort) {
        NoteSort.TITLE -> notes.sortedWith(compareBy<Note> { noteTitle(it.body).orEmpty().lowercase() }.thenByDescending { it.id })
        else -> notes.sortedWith(compareByDescending<Note> { it.sortTime(sort) }.thenByDescending { it.id })
    }
    val (pinned, others) = sorted.partition { it.pinned }
    val sections = mutableListOf<NoteSection>()
    if (pinned.isNotEmpty()) sections += NoteSection(SectionLabel.Pinned, pinned)
    if (others.isEmpty()) return sections

    if (!groupByDate || sort == NoteSort.TITLE) {
        sections += NoteSection(SectionLabel.Notes, others)
    } else {
        // Notes are already newest first, so groupBy keeps the sections in order too.
        others.groupBy { dateSection(it.sortTime(sort), now, zone) }
            .forEach { (label, group) -> sections += NoteSection(label, group) }
    }
    return sections
}

fun dateSection(millis: Long, now: Long, zone: ZoneId): SectionLabel {
    val day = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    return when {
        !day.isBefore(today) -> SectionLabel.Today
        day == today.minusDays(1) -> SectionLabel.Yesterday
        day.isAfter(today.minusDays(7)) -> SectionLabel.Previous7Days
        day.isAfter(today.minusDays(30)) -> SectionLabel.Previous30Days
        day.year == today.year -> SectionLabel.Month(YearMonth.from(day))
        else -> SectionLabel.Year(day.year)
    }
}
