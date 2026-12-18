package com.aungheinmin.notes.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// org.json is part of Android, so these run on Robolectric rather than the stubbed android.jar.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RichDocJsonTest {
    private val sample = RichDoc(
        listOf(
            RichLine("Team offsite"),
            RichLine("Agenda", style = LineStyle.HEADING),
            RichLine("Wins", list = ListKind.NUMBER, indent = 2),
            RichLine("Decide", marks = listOf(1, 1, 0x31, 0x31, 0x30, 0), list = ListKind.DASH),
            RichLine("Charger", check = true, quote = true),
            RichLine("wifi", style = LineStyle.MONOSPACED),
            RichLine(""),
        ),
    )

    @Test
    fun aDocRoundTrips() {
        assertEquals(sample, parseRichDoc(sample.toJson()))
    }

    @Test
    fun marksAndColorsAreStoredAsSeparateRuns() {
        val json = RichDoc(listOf(RichLine("Decide", marks = listOf(1, 1, 0x31, 0x31, 0x30, 0)))).toJson()
        assertEquals(
            """{"v":1,"blocks":[{"text":"Decide","marks":[[0,4,1]],"colors":[[2,5,3]]}]}""",
            json,
        )
    }

    @Test
    fun defaultsAreLeftOut() {
        assertEquals("""{"v":1,"blocks":[{"text":"Plain"},{"text":"Box","check":false}]}""",
            RichDoc(listOf(RichLine("Plain"), RichLine("Box", check = false))).toJson())
    }

    @Test
    fun unknownBlocksAreSkippedAndBadJsonFallsBackToTheBody() {
        val doc = parseRichDoc("""{"v":1,"blocks":[{"text":"A"},{"type":"table","rows":[["x"]]},{"text":"B"}]}""")
        assertEquals(listOf("A", "B"), doc!!.lines.map { it.text })
        assertNull(parseRichDoc("not json"))
        assertEquals(RichDoc.fromBody("☐ Pack"), loadRichDoc("☐ Pack", "not json"))
    }

    @Test
    fun outOfRangeRunsAreClipped() {
        val doc = parseRichDoc("""{"v":1,"blocks":[{"text":"Hi","marks":[[1,9,2]],"colors":[[0,1,99]],"indent":12}]}""")!!
        assertEquals(listOf(Marks.withColor(0, 5), Marks.ITALIC), doc.lines[0].marks)
        assertEquals(MAX_INDENT, doc.lines[0].indent)
    }

    @Test
    fun plainNotesStayPlain() {
        val doc = loadRichDoc("Trip\n☐ Pack\n☑ Book", null)
        assertNull(doc.docJsonOrNull())
        assertEquals("Trip\n☐ Pack\n☑ Book", doc.body)
        assertNotNull(parseRichDoc("""{"v":1,"blocks":[{"text":"Hi","style":"title"}]}""")!!.docJsonOrNull())
    }
}
