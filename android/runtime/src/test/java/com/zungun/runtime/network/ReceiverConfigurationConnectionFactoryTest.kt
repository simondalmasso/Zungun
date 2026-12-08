package com.zungun.runtime.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test
import java.net.HttpURLConnection
import java.net.NoRouteToHostException
import java.net.URL

class ReceiverConfigurationConnectionFactoryTest {
    private class FakeConnection(url: URL) : HttpURLConnection(url) {
        override fun connect() = Unit
        override fun disconnect() = Unit
        override fun usingProxy(): Boolean = false
    }

    private fun configuration(
        factory: ((URL) -> HttpURLConnection)? = null,
    ) = ReceiverConfiguration(
        endpointUrl = "https://relay.example.invalid",
        receiverId = "receiver-satellite-test",
        credentialProvider = CredentialProvider { "test-token-for-satellite-route" },
        httpConnectionFactory = factory,
    )

    @Test
    fun providedNetworkFactoryReceivesTheExactRequestUrl() {
        val requestUrl = URL("https://relay.example.invalid/api/v1/operations")
        val expected = FakeConnection(requestUrl)
        var actualUrl: URL? = null

        val connection = configuration { url ->
            actualUrl = url
            expected
        }.openConnection(requestUrl)

        assertSame(expected, connection)
        assertSame(requestUrl, actualUrl)
    }

    @Test
    fun injectedNoRouteFailureIsPropagatedWithoutDefaultNetworkFallback() {
        var factoryCalls = 0
        val failure = NoRouteToHostException("SATELLITE_NETWORK_UNAVAILABLE")

        val actual = assertThrows(NoRouteToHostException::class.java) {
            configuration {
                factoryCalls += 1
                throw failure
            }.openConnection(URL("https://relay.example.invalid/api/v1/operations"))
        }

        assertSame(failure, actual)
        assertEquals(1, factoryCalls)
    }
}
