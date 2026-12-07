package com.ikolvi.tracelet.sdk

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.verifyNoInteractions
import org.mockito.kotlin.whenever
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import uniffi.tracelet_core.TelematicsEngine
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class TraceletSdkTelematicsSpeedValidityTest {
    private lateinit var sdk: TraceletSdk
    private lateinit var engine: TelematicsEngine
    private lateinit var events: TraceletEventSender

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        sdk = TraceletSdk::class.java.getDeclaredConstructor(Context::class.java).apply {
            isAccessible = true
        }.newInstance(context)
        events = mock()
        sdk.setEventSender(events)
        engine = mock()
        whenever(engine.processFix(any(), any(), any(), any(), any())).thenReturn(emptyList())
        setPrivate("telematicsEngine", engine)
    }

    @After
    fun tearDown() {
        setPrivate("telematicsEngine", null)
        ConfigManager.resetInstance()
    }

    @Test
    fun `invalid speeds do not reach telematics or crash sampling`() {
        for (speed in listOf(-1.0, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)) {
            process(speed)
        }

        verifyNoInteractions(engine, events)
        assertTrue(crashSpeeds().isEmpty())
        assertEquals(0.0, getPrivate("lastSpeedMps"))
    }

    @Test
    fun `unavailable speed still updates crash and fall position without sampling speed`() {
        process(-1.0)
        assertEquals(36.7, getPrivate("lastLat"))
        assertEquals(117.1, getPrivate("lastLng"))

        process(-1.0, latitude = 36.8, longitude = 117.2)

        assertEquals(36.8, getPrivate("lastLat"))
        assertEquals(117.2, getPrivate("lastLng"))
        assertEquals(0.0, getPrivate("lastSpeedMps"))
        assertTrue(crashSpeeds().isEmpty())
        verifyNoInteractions(engine, events)
    }

    @Test
    fun `unavailable speed after movement cannot cause harsh braking`() {
        TelematicsEngine(null).use { realEngine ->
            // Give the Rust engine an exact one-second delta without relying on wall time.
            var fixTimeMs = 1_760_000_000_000L
            whenever(engine.processFix(any(), any(), any(), any(), any())).thenAnswer { call ->
                realEngine.processFix(
                    call.getArgument(0), call.getArgument(1),
                    call.getArgument(2), call.getArgument(3), fixTimeMs,
                )
            }
            process(3.0)
            fixTimeMs += 1000L

            // Treating -1 as a measurement would yield (-1 - 3) / 1 / 9.81 = -0.408g.
            process(-1.0)

            assertEquals(100.0, realEngine.currentScore())
            verifyNoInteractions(events)
            assertEquals(3.0, getPrivate("lastSpeedMps"))
            assertEquals(listOf(3.0), crashSpeeds())

            fixTimeMs += 1000L
            process(3.0)
            assertEquals(100.0, realEngine.currentScore())
            verifyNoInteractions(events)
            assertEquals(listOf(3.0, 3.0), crashSpeeds())
        }
    }

    @Test
    fun `crash sampling skips unavailable speeds when driving events are disabled`() {
        setPrivate("telematicsEngine", null)
        process(3.0)
        process(-1.0)

        assertEquals(3.0, getPrivate("lastSpeedMps"))
        assertEquals(listOf(3.0), crashSpeeds())
        verifyNoInteractions(engine, events)
    }

    @Test
    fun `measured zero still reaches telematics and crash sampling`() {
        process(0.0)

        verify(engine).processFix(eq(0.0), eq(-1.0), eq(36.7), eq(117.1), any())
        assertEquals(0.0, getPrivate("lastSpeedMps"))
        assertEquals(listOf(0.0), crashSpeeds())
    }

    private fun process(speed: Double, latitude: Double = 36.7, longitude: Double = 117.1) {
        val location = mapOf(
            "coords" to mapOf("latitude" to latitude, "longitude" to longitude, "speed" to speed),
        )
        TraceletSdk::class.java.getDeclaredMethod("processTelematics", Map::class.java).apply {
            isAccessible = true
        }.invoke(sdk, location)
    }

    @Suppress("UNCHECKED_CAST")
    private fun crashSpeeds(): List<Double> =
        (getPrivate("speedHistory") as ArrayDeque<Pair<Long, Double>>).map { it.second }

    private fun getPrivate(name: String): Any? =
        TraceletSdk::class.java.getDeclaredField(name).apply { isAccessible = true }.get(sdk)

    private fun setPrivate(name: String, value: Any?) {
        TraceletSdk::class.java.getDeclaredField(name).apply { isAccessible = true }.set(sdk, value)
    }
}
