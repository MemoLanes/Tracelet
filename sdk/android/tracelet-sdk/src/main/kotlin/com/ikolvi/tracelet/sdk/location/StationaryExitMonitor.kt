package com.ikolvi.tracelet.sdk.location

import android.location.Location
import android.os.SystemClock
import androidx.core.location.LocationCompat

internal class StationaryExitMonitor {
    private var anchor: Location? = null

    @Synchronized
    fun observeMoving(location: Location, now: Long = SystemClock.elapsedRealtime()) {
        if (isFresh(location, now) && location.accuracy <= LocationEngine.GPS_ACCURACY_THRESHOLD &&
            (anchor?.elapsedRealtimeNanos ?: 0L) < location.elapsedRealtimeNanos
        ) {
            anchor = Location(location)
        }
    }

    @Synchronized
    fun observeStationary(location: Location, threshold: Double, now: Long = SystemClock.elapsedRealtime()): Boolean {
        val anchor = this.anchor ?: return false
        return isFresh(location, now) && location.elapsedRealtimeNanos > anchor.elapsedRealtimeNanos &&
            location.distanceTo(anchor).toDouble() - anchor.accuracy - location.accuracy > threshold
    }

    @Synchronized
    fun reset() {
        anchor = null
    }

    private fun isFresh(location: Location, now: Long): Boolean {
        val ageMs = now - location.elapsedRealtimeNanos / 1_000_000L
        return location.elapsedRealtimeNanos > 0 && ageMs in 0L..15_000L &&
            location.latitude in -90.0..90.0 && location.longitude in -180.0..180.0 &&
            location.hasAccuracy() && location.accuracy.isFinite() && location.accuracy > 0 &&
            !LocationCompat.isMock(location)
    }
}
