package com.fiik.EditFlows.ui

object GestureMath {
    fun angleDelta(previousDegrees: Float, currentDegrees: Float): Float {
        return (currentDegrees - previousDegrees + 540f) % 360f - 180f
    }
}
