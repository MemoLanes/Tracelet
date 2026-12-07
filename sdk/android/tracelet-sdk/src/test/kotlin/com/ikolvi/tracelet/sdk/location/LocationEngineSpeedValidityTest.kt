package com.ikolvi.tracelet.sdk.location

import android.content.Context
import android.location.Location
import android.os.Build
import android.os.Looper
import android.os.SystemClock
import androidx.test.core.app.ApplicationProvider
import com.ikolvi.tracelet.sdk.ConfigManager
import com.ikolvi.tracelet.sdk.StateManager
import com.ikolvi.tracelet.sdk.TraceletEventSender
import com.ikolvi.tracelet.sdk.wrapper.TraceletServices
import com.ikolvi.tracelet.sdk.wrapper.TraceletServicesProvider
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.clearInvocations
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.R])
class LocationEngineSpeedValidityTest {
    private lateinit var engine: LocationEngine
    private lateinit var state: StateManager
    private lateinit var events: TraceletEventSender
    private val rawSpeeds = mutableListOf<Double>()
    private val motionSpeeds = mutableListOf<Double>()

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val provider = mock<TraceletServicesProvider>()
        whenever(provider.getLocationClient(any())).thenReturn(mock())
        TraceletServices.setProvider(provider)
        val config = ConfigManager.getInstance(context)
        config.reset(null)
        config.setConfig(mapOf("distanceFilter" to 0.0, "resolveAddress" to false, "persistMode" to 3))
        state = StateManager(context)
        state.reset()
        state.enabled = true
        events = mock()
        engine = LocationEngine(context, config, state, events)
        engine.rawSpeedSink = { rawSpeeds.add(it) }
        engine.speedMotionSpeedSink = { motionSpeeds.add(it) }
    }

    @After
    fun tearDown() {
        engine.destroy()
        TraceletServices.setProvider(null)
        ConfigManager.resetInstance()
    }

    @Test
    fun `enrichment preserves absent platform speed`() {
        val location = fix()
        assertFalse(location.hasSpeed())
        assertEquals(0f, location.speed)
        assertEquals(-1.0, serializedSpeed(engine.enrichLocation(location, "watchPosition")), 0.0)
    }

    @Test
    fun `enrichment preserves measured zero`() {
        val location = fix(speed = 0f)
        assertTrue(location.hasSpeed())
        assertEquals(0.0, serializedSpeed(engine.enrichLocation(location, "watchPosition")), 0.0)
    }

    @Test
    fun `enrichment rejects invalid platform speeds`() {
        for (speed in listOf(-1f, Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY)) {
            assertEquals(-1.0, serializedSpeed(engine.enrichLocation(fix(speed = speed), "location")), 0.0)
        }
    }

    @Test
    fun `enrichment retains an explicitly supplied derived speed`() {
        assertEquals(4.5, serializedSpeed(engine.enrichLocation(fix(), "location", speed = 4.5)), 0.0)
    }

    @Test
    fun `startup without speed records unknown and preserves internal fallback`() {
        assertEquals(-1.0, deliver(fix(), startup = true), 0.0)
        assertEquals(-1.0, engine.lastEffectiveSpeed, 0.0)
        assertEquals(listOf(0.0), rawSpeeds)
        // The existing motion evidence gate treats missing speed as unavailable.
        assertEquals(listOf(-1.0), motionSpeeds)
    }

    @Test
    fun `startup with measured zero records zero`() {
        assertEquals(0.0, deliver(fix(speed = 0f), startup = true), 0.0)
        assertEquals(listOf(0.0), rawSpeeds)
        assertEquals(listOf(0.0), motionSpeeds)
    }

    @Test
    fun `startup with measured movement retains that speed`() {
        assertEquals(6.0, deliver(fix(speed = 6f), startup = true), 0.0)
        assertEquals(listOf(6.0), rawSpeeds)
        assertEquals(listOf(6.0), motionSpeeds)
    }

    @Test
    fun `startup cannot record speed derived across sessions`() {
        deliver(fix(speed = 2f))
        advance(1000)
        assertEquals(-1.0, deliver(fix(metres = 5000.0, millisIn = 600_000), startup = true), 0.0)
        assertEquals(0.0, rawSpeeds.last(), 0.0)
        assertEquals(-1.0, motionSpeeds.last(), 0.0)
    }

    @Test
    fun `first ordinary fix without speed also records unknown`() {
        assertEquals(-1.0, deliver(fix()), 0.0)
        assertEquals(listOf(0.0), rawSpeeds)
        assertEquals(listOf(-1.0), motionSpeeds)
    }

    @Test
    fun `ordinary measured zero survives coordinate drift`() {
        deliver(fix(speed = 0f))
        advance(1000)
        assertEquals(0.0, deliver(fix(metres = 50.0, millisIn = 1000, speed = 0f)), 0.0)
        assertEquals(listOf(0.0, 0.0), rawSpeeds)
        assertEquals(listOf(0.0, 0.0), motionSpeeds)
    }

    @Test
    fun `ordinary fixes still derive speed and accumulate distance`() {
        deliver(fix())
        advance(10_000)
        assertEquals(5.0, deliver(fix(metres = 50.0, millisIn = 10_000)), 0.1)
        assertEquals(5.0, rawSpeeds.last(), 0.1)
        assertEquals(5.0, motionSpeeds.last(), 0.1)
        assertEquals(50.0, state.odometer, 1.0)
    }

    @Test
    fun `sub 500 millisecond deltas cannot supply a serialized speed`() {
        deliver(fix())
        advance(2)
        assertEquals(-1.0, deliver(fix(metres = 0.05, millisIn = 2)), 0.0)
        assertEquals(0.0, rawSpeeds.last(), 0.0)
        assertEquals(-1.0, motionSpeeds.last(), 0.0)
    }

    private fun fix(metres: Double = 0.0, millisIn: Long = 0, speed: Float? = null) = Location("gps").apply {
        latitude = 36.7 + metres / 111_320
        longitude = 117.1
        accuracy = 5f
        if (speed != null) this.speed = speed
        time = 1_760_000_000_000L + millisIn
        elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
    }

    private fun advance(millis: Long) = shadowOf(Looper.getMainLooper()).idleFor(millis, TimeUnit.MILLISECONDS)

    private fun deliver(location: Location, startup: Boolean = false): Double {
        clearInvocations(events)
        LocationEngine::class.java.getDeclaredMethod(
            "onLocationReceived", Location::class.java, String::class.java, Boolean::class.javaPrimitiveType,
        ).apply { isAccessible = true }.invoke(engine, location, "location", startup)
        shadowOf(Looper.getMainLooper()).idle()
        val delivered = argumentCaptor<Map<String, Any?>>()
        verify(events).sendLocation(delivered.capture())
        return serializedSpeed(delivered.firstValue)
    }

    private fun serializedSpeed(location: Map<String, Any?>) =
        ((location["coords"] as Map<*, *>)["speed"] as Number).toDouble()
}
