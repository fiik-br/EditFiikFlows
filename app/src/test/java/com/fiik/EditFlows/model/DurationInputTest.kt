package com.fiik.EditFlows.model

import com.fiik.EditFlows.timeline.TimeFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DurationInputTest {
    @Test
    fun `parses minutes and seconds into milliseconds`() {
        assertEquals(10_000L, DurationInput.parse("0", "10"))
        assertEquals(75_000L, DurationInput.parse("1", "15"))
        assertEquals(1_000L, DurationInput.parse("0", "1"))
    }

    @Test
    fun `accepts decimal seconds with comma or dot`() {
        assertEquals(10_500L, DurationInput.parse("0", "10.5"))
        assertEquals(10_500L, DurationInput.parse("0", "10,5"))
    }

    @Test
    fun `accepts exactly 60 minutes and rejects beyond`() {
        assertEquals(3_600_000L, DurationInput.parse("60", "0"))
        assertNull(DurationInput.parse("60", "1"))
        assertNull(DurationInput.parse("61", "0"))
    }

    @Test
    fun `rejects invalid or below the minimum`() {
        assertNull(DurationInput.parse("", ""))
        assertNull(DurationInput.parse("0", ""))
        assertNull(DurationInput.parse(null, "10"))
        assertNull(DurationInput.parse("abc", "10"))
        assertNull(DurationInput.parse("0", "abc"))
        assertNull(DurationInput.parse("0", "0.9"))
        assertNull(DurationInput.parse("0", "-5"))
    }

    @Test
    fun `format fills minutes and seconds fields`() {
        val (minutes, seconds) = DurationInput.format(10_500L)
        assertEquals("0", minutes)
        assertEquals("10.5", seconds)
    }

    @Test
    fun `formatSummary reuses TimeFormat clock`() {
        assertEquals(TimeFormat.clock(10_000L), DurationInput.formatSummary(10_000L))
        assertEquals(TimeFormat.clock(90_000L), DurationInput.formatSummary(90_000L))
    }
}
