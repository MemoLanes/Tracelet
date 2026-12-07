package com.ikolvi.tracelet.sdk.location

import android.location.Location
import androidx.core.location.LocationCompat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class StationaryExitMonitorTest {
    private val now = 1_000_000L
    private val monitor = StationaryExitMonitor()

    @Test
    fun displacementKeepsTheMovingAnchorAndSubtractsBothErrors() {
        monitor.observeMoving(fix(0.0, accuracy = 30f, offset = -3_000), now)

        assertFalse(monitor.observeStationary(fix(0.003, offset = -2_000), 500.0, now))
        assertFalse(monitor.observeStationary(fix(0.0048, accuracy = 20f, offset = -1_000), 500.0, now))
        assertTrue(monitor.observeStationary(fix(0.005, accuracy = 20f), 500.0, now))
    }

    @Test
    fun firstFreshFixCanWakeAfterALongGap() {
        val beforeGap = now - 600_000
        monitor.observeMoving(fix(0.0, offset = -600_000), beforeGap)

        assertFalse(monitor.observeStationary(fix(0.01, offset = -16_000), 500.0, now))
        assertTrue(monitor.observeStationary(fix(0.01), 500.0, now))
    }

    @Test
    fun invalidOrInaccurateMovingFixesCannotAnchor() {
        val invalid = listOf(
            fix(0.0, accuracy = 51f),
            fix(0.0).also { LocationCompat.setMock(it, true) },
            fix(0.0, offset = -16_000),
            fix(0.0, offset = 1),
            fix(91.0),
            fix(0.0).also { it.longitude = 181.0 },
            fix(0.0).also { it.elapsedRealtimeNanos = 0L },
            fix(0.0).also { it.removeAccuracy() },
            fix(0.0, accuracy = 0f),
            fix(0.0, accuracy = Float.NaN),
            fix(0.0, accuracy = Float.POSITIVE_INFINITY),
        )
        for (location in invalid) {
            monitor.observeMoving(location, now)
            assertFalse(monitor.observeStationary(fix(0.01, offset = 1_000), 500.0, now + 1_000))
        }
    }

    @Test
    fun theAnchorOnlyAdvancesForNewerMovingFixes() {
        monitor.observeMoving(fix(0.0, offset = -3_000), now)
        monitor.observeMoving(fix(0.006, accuracy = 50f, offset = -1_000), now)
        monitor.observeMoving(fix(0.009, offset = -2_000), now)
        monitor.observeMoving(fix(0.009, offset = -1_000), now)

        assertFalse(monitor.observeStationary(fix(0.003), 500.0, now))
        assertFalse(monitor.observeStationary(fix(0.009), 500.0, now))
        assertTrue(monitor.observeStationary(fix(0.012), 500.0, now))
    }

    @Test
    fun stationaryFixesMustBeValidFreshAndNewerThanTheAnchor() {
        monitor.observeMoving(fix(0.0, offset = -3_000), now)
        val invalid = listOf(
            fix(0.01, offset = -3_000),
            fix(0.01, offset = -4_000),
            fix(0.01, offset = -16_000),
            fix(0.01, offset = 1),
            fix(0.01).also { LocationCompat.setMock(it, true) },
            fix(Double.NaN),
            fix(0.01).also { it.longitude = Double.POSITIVE_INFINITY },
            fix(0.01).also { it.removeAccuracy() },
            fix(0.01, accuracy = 0f),
            fix(0.01, accuracy = Float.NaN),
            fix(0.01, accuracy = Float.POSITIVE_INFINITY),
        )
        for (location in invalid) {
            assertFalse(monitor.observeStationary(location, 500.0, now))
        }
        assertTrue(monitor.observeStationary(fix(0.01, accuracy = 100f), 500.0, now))
    }

    @Test
    fun resetClearsACopiedMovingAnchor() {
        val location = fix(0.0, offset = -1_000)
        monitor.observeMoving(location, now)
        location.latitude = 0.01
        assertTrue(monitor.observeStationary(fix(0.01), 500.0, now))

        monitor.reset()

        assertFalse(monitor.observeStationary(fix(0.01), 500.0, now))
    }

    private fun fix(latitude: Double, accuracy: Float = 10f, offset: Long = 0) = Location("gps").apply {
        this.latitude = latitude
        longitude = 0.0
        this.accuracy = accuracy
        elapsedRealtimeNanos = (now + offset) * 1_000_000L
    }
}
