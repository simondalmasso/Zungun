package com.zungun.pocket.transport

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test
import java.net.HttpURLConnection
import java.net.NoRouteToHostException
import java.net.URL

class SatelliteOnlyHttpConnectionFactoryTest {
    private class FakeConnection(url: URL) : HttpURLConnection(url) {
        override fun connect() = Unit
        override fun disconnect() = Unit
        override fun usingProxy(): Boolean = false
    }

    @Test
    fun rejectsNonHttpsUrlBeforeSelectingAnyNetwork() {
        var providerCalls = 0
        val factory = SatelliteOnlyHttpConnectionFactory(
            SatelliteNetworkConnectionProvider {
                providerCalls += 1
                null
            }
        )

        val failure = assertThrows(IllegalArgumentException::class.java) {
            factory.open(URL("http://example.invalid/messages"))
        }

        assertEquals("SATELLITE_TRANSPORT_REQUIRES_HTTPS", failure.message)
        assertEquals(0, providerCalls)
    }

    @Test
    fun missingSatelliteNetworkFailsBeforeOpeningAnyConnection() {
        var providerCalls = 0
        val factory = SatelliteOnlyHttpConnectionFactory(
            SatelliteNetworkConnectionProvider {
                providerCalls += 1
                null
            }
        )

        val failure = assertThrows(NoRouteToHostException::class.java) {
            factory.open(URL("https://example.invalid/messages"))
        }

        assertEquals("SATELLITE_NETWORK_UNAVAILABLE", failure.message)
        assertEquals(1, providerCalls)
    }

    @Test
    fun requestIsOpenedOnlyByTheSelectedSatelliteNetwork() {
        val url = URL("https://example.invalid/messages")
        val expected = FakeConnection(url)
        var openedUrl: URL? = null
        var networkSelections = 0
        val factory = SatelliteOnlyHttpConnectionFactory(
            SatelliteNetworkConnectionProvider {
                networkSelections += 1
                SatelliteNetworkConnection { requestedUrl ->
                    openedUrl = requestedUrl
                    expected
                }
            }
        )

        val actual = factory.open(url)

        assertSame(expected, actual)
        assertSame(url, openedUrl)
        assertEquals(1, networkSelections)
    }

    @Test
    fun selectedNetworkFailurePropagatesWithoutTryingAnotherNetwork() {
        var networkSelections = 0
        var connectionAttempts = 0
        val factory = SatelliteOnlyHttpConnectionFactory(
            SatelliteNetworkConnectionProvider {
                networkSelections += 1
                SatelliteNetworkConnection {
                    connectionAttempts += 1
                    throw NoRouteToHostException("SATELLITE_LINK_LOST")
                }
            }
        )

        val failure = assertThrows(NoRouteToHostException::class.java) {
            factory.open(URL("https://example.invalid/messages"))
        }

        assertEquals("SATELLITE_LINK_LOST", failure.message)
        assertEquals(1, networkSelections)
        assertEquals(1, connectionAttempts)
    }
}
