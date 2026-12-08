package com.zungun.pocket.transport

import java.io.IOException
import java.net.HttpURLConnection
import java.net.NoRouteToHostException
import java.net.URL

/** A request opener permanently scoped to one Android Network supplied by the monitor. */
fun interface SatelliteNetworkConnection {
    fun openConnection(url: URL): HttpURLConnection
}

/** Supplies a fresh, currently eligible satellite network for each HTTP request. */
fun interface SatelliteNetworkConnectionProvider {
    fun currentSatelliteNetwork(): SatelliteNetworkConnection?
}

/**
 * Opens HTTP(S) requests only through a satellite Network.
 *
 * No default URLConnection path exists here: missing or lost satellite service
 * fails before opening a socket and never falls back to Wi-Fi or cellular.
 */
class SatelliteOnlyHttpConnectionFactory(
    private val networkProvider: SatelliteNetworkConnectionProvider
) {
    @Throws(IOException::class)
    fun open(url: URL): HttpURLConnection {
        require(url.protocol.equals("https", ignoreCase = true)) {
            "SATELLITE_TRANSPORT_REQUIRES_HTTPS"
        }
        val satelliteNetwork = networkProvider.currentSatelliteNetwork()
            ?: throw NoRouteToHostException("SATELLITE_NETWORK_UNAVAILABLE")
        return satelliteNetwork.openConnection(url)
    }
}
