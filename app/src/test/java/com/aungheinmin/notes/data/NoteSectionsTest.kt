package com.aungheinmin.notes.data

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneOffset

class NoteSectionsTest {
    private val zone = ZoneOffset.UTC
    private val now = at(2026, 12, 16)

    private fun at(year: Int, month: Int, day: Int) =
        LocalDateTime.of(year, month, day, 12, 0).toInstant(zone).toEpochMilli()

    private fun note(id: Long, body: String, updated: Long, created: Long = updated, pinned: Boolean = false) =
        Note(id = id, body = body, createdAt = created, updatedAt = updated, pinned = pinned)

    @Test
    fun datesFallIntoAppleStyleSections() {
        assertEquals(SectionLabel.Today, dateSection(at(2026, 12, 16), now, zone))
        assertEquals(SectionLabel.Yesterday, dateSection(at(2026, 12, 15), now, zone))
        assertEquals(SectionLabel.Previous7Days, dateSection(at(2026, 12, 10), now, zone))
        assertEquals(SectionLabel.Previous30Days, dateSection(at(2026, 12, 9), now, zone))
        assertEquals(SectionLabel.Previous30Days, dateSection(at(2026, 11, 17), now, zone))
        assertEquals(SectionLabel.Month(YearMonth.of(2026, 11)), dateSection(at(2026, 11, 16), now, zone))
        assertEquals(SectionLabel.Year(2025), dateSection(at(2025, 12, 31), now, zone))
    }

    @Test
    fun pinnedComeFirstThenDateSectionsNewestFirst() {
        val notes = listOf(
            note(1, "Old", at(2025, 3, 1)),
            note(2, "Today", at(2026, 12, 16)),
            note(3, "Pinned", at(2024, 1, 1), pinned = true),
            note(4, "Yesterday", at(2026, 12, 15)),
        )
        val sections = arrangeNotes(notes, NoteSort.EDITED, groupByDate = true, now = now, zone = zone)
        assertEquals(
            listOf(
                SectionLabel.Pinned to listOf("Pinned"),
                SectionLabel.Today to listOf("Today"),
                SectionLabel.Yesterday to listOf("Yesterday"),
                SectionLabel.Year(2025) to listOf("Old"),
            ),
            sections.map { it.label to it.notes.map(Note::body) },
        )
    }

    @Test
    fun sortingByCreatedUsesTheCreationDate() {
        val notes = listOf(
            note(1, "Edited lately", updated = at(2026, 12, 16), created = at(2026, 1, 5)),
            note(2, "Created lately", updated = at(2026, 12, 1), created = at(2026, 12, 1)),
        )
        val sections = arrangeNotes(notes, NoteSort.CREATED, groupByDate = true, now = now, zone = zone)
        assertEquals(listOf("Created lately", "Edited lately"), sections.flatMap { it.notes }.map(Note::body))
        assertEquals(SectionLabel.Month(YearMonth.of(2026, 1)), sections.last().label)
    }

    @Test
    fun sortingByTitleIgnoresCaseAndDoesNotGroupByDate() {
        val notes = listOf(note(1, "banana", 1), note(2, "Apple", 2), note(3, "cherry", 3))
        val sections = arrangeNotes(notes, NoteSort.TITLE, groupByDate = true, now = now, zone = zone)
        assertEquals(listOf(NoteSection(SectionLabel.Notes, listOf(notes[1], notes[0], notes[2]))), sections)
    }

    @Test
    fun withoutDateGroupingEverythingUnpinnedIsOneSection() {
        val notes = listOf(note(1, "A", at(2026, 12, 16)), note(2, "B", at(2020, 1, 1)))
        val sections = arrangeNotes(notes, NoteSort.EDITED, groupByDate = false, now = now, zone = zone)
        assertEquals(listOf(SectionLabel.Notes), sections.map { it.label })
    }
}
