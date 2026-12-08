package com.zungun.pocket.transport

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build

/**
 * Observes only Android networks explicitly identified as satellite.
 * Provider data entitlement is a separate verified input and is never inferred
 * from GPS, cellular transport, or Internet validation.
 */
class SatelliteNetworkMonitor(context: Context) : SatelliteNetworkConnectionProvider {
    private companion object {
        const val NET_CAPABILITY_NOT_BANDWIDTH_CONSTRAINED = 37
    }

    private val connectivity =
        context.applicationContext.getSystemService(ConnectivityManager::class.java)

    override fun currentSatelliteNetwork(): SatelliteNetworkConnection? {
        if (Build.VERSION.SDK_INT < SatelliteOnlyRoutePolicy.MIN_SATELLITE_TRANSPORT_API) {
            return null
        }

        for (network in connectivity.allNetworks) {
            val capabilities = connectivity.getNetworkCapabilities(network) ?: continue
            if (!capabilities.hasTransport(NetworkCapabilities.TRANSPORT_SATELLITE)) continue
            if (!capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) continue

            return SatelliteNetworkConnection { url ->
                val connection = network.openConnection(url)
                connection as? java.net.HttpURLConnection
                    ?: throw java.io.IOException("SATELLITE_HTTP_CONNECTION_UNAVAILABLE")
            }
        }
        return null
    }

    fun currentSnapshot(
        entitlement: ProviderDataEntitlement = ProviderDataEntitlement.UNKNOWN,
        nowMillis: Long = System.currentTimeMillis()
    ): SatelliteRouteSnapshot {
        if (Build.VERSION.SDK_INT < SatelliteOnlyRoutePolicy.MIN_SATELLITE_TRANSPORT_API) {
            return SatelliteRouteSnapshot(
                apiLevel = Build.VERSION.SDK_INT,
                satelliteTransportPresent = false,
                observedAtMillis = nowMillis,
                providerDataEntitlement = entitlement
            )
        }

        val present = currentSatelliteNetwork() != null

        return SatelliteRouteSnapshot(
            apiLevel = Build.VERSION.SDK_INT,
            satelliteTransportPresent = present,
            observedAtMillis = nowMillis,
            providerDataEntitlement = entitlement
        )
    }

    fun observe(
        entitlement: ProviderDataEntitlement = ProviderDataEntitlement.UNKNOWN,
        onChanged: (SatelliteRouteSnapshot) -> Unit
    ): AutoCloseable {
        if (Build.VERSION.SDK_INT < SatelliteOnlyRoutePolicy.MIN_SATELLITE_TRANSPORT_API) {
            onChanged(currentSnapshot(entitlement))
            return AutoCloseable { }
        }

        val requestBuilder = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addTransportType(NetworkCapabilities.TRANSPORT_SATELLITE)

        // Capability 37 is introduced through Android 15 U Extensions 16 /
        // Android 16. Removing an unknown capability on older supported builds
        // is harmless; on newer builds it admits bandwidth-constrained NTN.
        requestBuilder.removeCapability(NET_CAPABILITY_NOT_BANDWIDTH_CONSTRAINED)
        val request = requestBuilder.build()

        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                onChanged(snapshotFor(network, entitlement))
            }

            override fun onCapabilitiesChanged(
                network: Network,
                networkCapabilities: NetworkCapabilities
            ) {
                onChanged(
                    SatelliteRouteSnapshot(
                        apiLevel = Build.VERSION.SDK_INT,
                        satelliteTransportPresent = networkCapabilities
                            .hasTransport(NetworkCapabilities.TRANSPORT_SATELLITE) &&
                            networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET),
                        observedAtMillis = System.currentTimeMillis(),
                        providerDataEntitlement = entitlement
                    )
                )
            }

            override fun onLost(network: Network) {
                onChanged(currentSnapshot(entitlement))
            }
        }

        try {
            connectivity.registerNetworkCallback(request, callback)
        } catch (_: SecurityException) {
            onChanged(unavailableSnapshot())
            return AutoCloseable { }
        } catch (_: IllegalArgumentException) {
            // Some OEM/framework combinations can reject an unsupported NTN
            // capability/request. Treat that as unavailable; never fall back.
            onChanged(unavailableSnapshot())
            return AutoCloseable { }
        }

        return AutoCloseable {
            runCatching { connectivity.unregisterNetworkCallback(callback) }
        }
    }

    private fun unavailableSnapshot() = SatelliteRouteSnapshot(
        apiLevel = Build.VERSION.SDK_INT,
        satelliteTransportPresent = false,
        observedAtMillis = System.currentTimeMillis(),
        providerDataEntitlement = ProviderDataEntitlement.UNKNOWN
    )

    private fun snapshotFor(
        network: Network,
        entitlement: ProviderDataEntitlement
    ): SatelliteRouteSnapshot {
        val capabilities = connectivity.getNetworkCapabilities(network)
        return SatelliteRouteSnapshot(
            apiLevel = Build.VERSION.SDK_INT,
            satelliteTransportPresent =
                capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_SATELLITE) == true &&
                    capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET),
            observedAtMillis = System.currentTimeMillis(),
            providerDataEntitlement = entitlement
        )
    }
}
