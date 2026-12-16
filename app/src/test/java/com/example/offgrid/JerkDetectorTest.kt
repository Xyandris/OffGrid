package com.example.offgrid

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class JerkDetectorTest {
    private val detector = JerkDetector()

    private fun sample(ms: Long, x: Float = 0f, y: Float = 0f, z: Float = 9.81f) =
        detector.addSample(x, y, z, ms * 1_000_000L)

    @Test fun firstSampleNeverTriggers() {
        assertFalse(sample(0, x = 25f))
    }

    @Test fun stableGravityAndSmallMovementsAreIgnored() {
        assertFalse(sample(0))
        assertFalse(sample(20, x = 0.3f))
        assertFalse(sample(40, y = 0.8f))
        assertFalse(sample(60, x = 2f, y = 0.6f))
    }

    @Test fun suddenPullTriggersOnAnyAxis() {
        assertFalse(sample(0))
        assertTrue(sample(20, x = 11f))
        detector.reset()
        assertFalse(sample(40))
        assertTrue(sample(60, y = -11f))
        detector.reset()
        assertFalse(sample(80))
        assertTrue(sample(100, z = 20f))
    }

    @Test fun combinedAxesAreMeasuredAsAVector() {
        assertFalse(sample(0))
        assertTrue(sample(20, x = 6f, y = 6f))
    }

    @Test fun constantAccelerationAndSlowChangesDoNotTrigger() {
        assertFalse(sample(0, x = 15f))
        assertFalse(sample(20, x = 15f))
        assertFalse(sample(220, x = 24f))
        assertFalse(sample(240, x = 24f))
    }

    @Test fun rapidButTinyChangesDoNotTrigger() {
        assertFalse(sample(0))
        assertFalse(sample(5, x = 4f))
    }

    @Test fun regressiveAndDuplicateTimestampsAreIgnored() {
        assertFalse(sample(100))
        assertFalse(sample(100, x = 20f))
        assertFalse(sample(90, x = 20f))
        assertFalse(sample(120))
    }

    @Test fun veryShortIntervalsDoNotTrigger() {
        assertFalse(sample(0))
        assertFalse(sample(1, x = 15f))
    }

    @Test fun staleSampleReestablishesBaseline() {
        assertFalse(sample(0))
        assertFalse(sample(500, x = 20f))
        assertFalse(sample(520, x = 20f))
        assertTrue(sample(540))
    }

    @Test fun invalidReadingsResetBaseline() {
        assertFalse(sample(0))
        assertFalse(sample(20, x = Float.NaN))
        assertFalse(sample(40, x = 20f))
        assertFalse(sample(60, x = Float.POSITIVE_INFINITY))
        assertFalse(sample(80))
    }

    @Test fun restartingListenerRequiresNewBaseline() {
        assertFalse(sample(0))
        assertTrue(sample(20, x = 20f))
        detector.reset()
        assertFalse(sample(40))
        assertTrue(sample(60, x = 20f))
    }
}
