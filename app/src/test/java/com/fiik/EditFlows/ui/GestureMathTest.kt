package com.fiik.EditFlows.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class GestureMathTest {
    @Test
    fun `angle delta takes shortest path across 180 degrees`() {
        assertEquals(20f, GestureMath.angleDelta(170f, -170f), 0f)
        assertEquals(-20f, GestureMath.angleDelta(-170f, 170f), 0f)
        assertEquals(35f, GestureMath.angleDelta(10f, 45f), 0f)
    }
}
