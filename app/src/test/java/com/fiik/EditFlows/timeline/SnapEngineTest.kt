package com.fiik.EditFlows.timeline

import org.junit.Assert.assertEquals
import org.junit.Test

class SnapEngineTest {
    @Test
    fun playheadHasPriorityOverOtherTargets() {
        val result = SnapEngine.snap(
            candidateMs = 1995L,
            playheadMs = 2000L,
            clipEdges = listOf(1990L),
            audioEdges = listOf(1998L),
            keyframes = listOf(1999L),
            toleranceMs = 10L
        )
        assertEquals(SnapSource.PLAYHEAD, result?.source)
        assertEquals(2000L, result?.timeMs)
    }

    @Test
    fun returnsNullWhenNoTargetIsClose() {
        val result = SnapEngine.snap(
            candidateMs = 1500L,
            playheadMs = 2000L,
            clipEdges = emptyList(),
            audioEdges = emptyList(),
            keyframes = emptyList(),
            toleranceMs = 10L
        )
        assertEquals(null, result)
    }

    @Test
    fun clipEdgeIsUsedWhenPlayheadIsFar() {
        val result = SnapEngine.snap(
            candidateMs = 3002L,
            playheadMs = 1000L,
            clipEdges = listOf(3000L),
            audioEdges = emptyList(),
            keyframes = emptyList(),
            toleranceMs = 10L
        )
        assertEquals(SnapSource.CLIP_EDGE, result?.source)
        assertEquals(3000L, result?.timeMs)
    }
}
