package com.ikolvi.tracelet.sdk.location

import android.Manifest
import android.app.Application
import android.content.Context
import android.os.Build
import androidx.test.core.app.ApplicationProvider
import com.ikolvi.tracelet.sdk.ConfigManager
import com.ikolvi.tracelet.sdk.wrapper.TraceletLocationCallback
import com.ikolvi.tracelet.sdk.wrapper.TraceletLocationClient
import com.ikolvi.tracelet.sdk.wrapper.TraceletServices
import com.ikolvi.tracelet.sdk.wrapper.TraceletServicesProvider
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.doThrow
import org.mockito.kotlin.mock
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.verifyNoInteractions
import org.mockito.kotlin.whenever
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.R])
class LocationEngineWatcherCleanupTest {
    private lateinit var engine: LocationEngine
    private lateinit var client: TraceletLocationClient

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        shadowOf(context as Application).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        client = mock()
        val provider = mock<TraceletServicesProvider>()
        whenever(provider.getLocationClient(any())).thenReturn(client)
        TraceletServices.setProvider(provider)
        val config = mock<ConfigManager>()
        engine = LocationEngine(context, config, mock(), mock())
    }

    @After
    fun tearDown() {
        TraceletServices.setProvider(null)
    }

    @Test
    fun `stopping an unknown watcher does not call the provider`() {
        assertFalse(engine.stopWatchPosition(99))
        verifyNoInteractions(client)
    }

    @Test
    fun `failed removal retains the watcher for retry`() {
        val watchId = engine.watchPosition(emptyMap())
        assertTrue(watchId >= 0)
        val callback = argumentCaptor<TraceletLocationCallback>()
        verify(client).requestLocationUpdates(any(), callback.capture(), any())
        val error = SecurityException("Native watcher removal failed")
        doThrow(error).doNothing().whenever(client).removeLocationUpdates(callback.firstValue)

        assertSame(error, assertThrows(SecurityException::class.java) { engine.stopWatchPosition(watchId) })
        assertTrue(engine.stopWatchPosition(watchId))
        assertFalse(engine.stopWatchPosition(watchId))
        verify(client, times(2)).removeLocationUpdates(callback.firstValue)
    }

    @Test
    fun `stop all retains failed and unattempted watchers and removes successful entries`() {
        val watchIds = List(3) { engine.watchPosition(emptyMap()) }
        assertTrue(watchIds.all { it >= 0 })
        val callbacks = argumentCaptor<TraceletLocationCallback>()
        verify(client, times(3)).requestLocationUpdates(any(), callbacks.capture(), any())
        val attempts = mutableListOf<TraceletLocationCallback>()
        val error = IllegalStateException("Native watcher removal failed")
        doAnswer {
            attempts.add(it.getArgument(0))
            if (attempts.size == 2) throw error
            Unit
        }.whenever(client).removeLocationUpdates(any())

        assertSame(error, assertThrows(IllegalStateException::class.java) { engine.stopAllWatchers() })
        val removedCallback = attempts[0]
        val failedCallback = attempts[1]
        assertFalse(engine.stopWatchPosition(watchIds[callbacks.allValues.indexOf(removedCallback)]))

        engine.stopAllWatchers()

        watchIds.forEach { assertFalse(engine.stopWatchPosition(it)) }
        callbacks.allValues.forEach {
            verify(client, times(if (it === failedCallback) 2 else 1)).removeLocationUpdates(it)
        }
    }
}
