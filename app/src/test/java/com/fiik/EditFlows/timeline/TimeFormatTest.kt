package com.fiik.EditFlows.timeline

import org.junit.Assert.assertEquals
import org.junit.Test

class TimeFormatTest {
    @Test
    fun clockShowsMinutesSecondsAndTenths() {
        assertEquals("0:00.0", TimeFormat.clock(0L))
        assertEquals("0:05.2", TimeFormat.clock(5200L))
        assertEquals("1:30.5", TimeFormat.clock(90_500L))
    }

    @Test
    fun rulerLabelCanHideTenths() {
        assertEquals("0:05", TimeFormat.rulerLabel(5000L, false))
        assertEquals("0:00.5", TimeFormat.rulerLabel(500L, true))
        assertEquals("2:00", TimeFormat.rulerLabel(120_000L, false))
    }

    @Test
    fun negativeTimesAreClamped() {
        assertEquals("0:00.0", TimeFormat.clock(-2000L))
    }
}
