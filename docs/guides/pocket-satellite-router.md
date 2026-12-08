# Zungun Pocket — Android satellite-only routing

## Product boundary

The native Android app is now being changed to use **satellite IP only**. This is not a claim that every Android phone can connect to a satellite. The app uses the IP network that Android exposes with `NetworkCapabilities.TRANSPORT_SATELLITE`; if that network is absent, it does not send over Wi-Fi or terrestrial cellular and the message remains local/queued.

The PWA at `/chat` remains an ordinary HTTPS web client and is **not satellite-only**. SMS over terrestrial cellular, SMS-over-satellite exposed through the dialer/messaging stack, Wi-Fi to a satellite terminal, GPS/GNSS, Wi-Fi Direct and local radio are distinct transports and are not accepted as the app's satellite bearer.

## Full research record

See [Global 5G-NTN / direct-to-device landscape for Zungun Android](../research/2026-12-08-5g-ntn-android-protocol-landscape.md) for the international standards, regional deployments, regulatory findings and multilingual source review.

## Standards and Android API boundary

There is no universal app-layer satellite chat protocol that any third-party Android app can use across every carrier and handset.

- **3GPP 5G-NTN** is the radio/network standards family. It includes NR-NTN and IoT-NTN and is specified from Release 17 onward; Release 19 adds further NR-NTN and IoT-NTN improvements.
- **ITU-R M.2177-0 (February 2026)** specifies the satellite radio interfaces for IMT-2020 (5G-NTN). It standardizes radio access, not Zungun's application message format.
- **Android AOSP** integrates NTN support in the telephony framework and modem HAL. Supported device/OEM/carrier combinations may expose satellite IP as a standard Android `Network`.
- **GSMA TS.43** is a service-entitlement/configuration mechanism being extended for NTN use cases; it is not a cross-vendor chat framing or end-to-end delivery protocol.
- Low-level `SatelliteManager.sendDatagram` is a system/OEM API guarded by the privileged `SATELLITE_COMMUNICATION` permission. Zungun does not request this permission and does not pretend it is available to an ordinary Play application.

Official starting points:
- [Android constrained satellite networks](https://developer.android.com/develop/connectivity/satellite/constrained-networks)
- [Android AOSP satellite connectivity](https://source.android.com/docs/core/connect/satellite)
- [Android Network.openConnection](https://developer.android.com/reference/android/net/Network#openConnection(java.net.URL))
- [3GPP Release 19 NR-NTN phase 3 change request](https://portal.3gpp.org/DesktopModules/CRs/CrDetails.aspx?CrId=584246)
- [ITU-R M.2177-0](https://www.itu.int/rec/R-REC-M.2177-0-202602-I/en)
- [GSMA: Taking entitlement into the skies](https://www.gsma.com/get-involved/working-groups/working-groups/terminal-steering-group-working-groups/taking-entitlement-into-the-skies/)

## Native app implementation contract

The app-level network path is deliberately strict:

1. The consuming app manifest declares `android.telephony.PROPERTY_SATELLITE_DATA_OPTIMIZED` and `ACCESS_NETWORK_STATE`. The library does not self-opt-in on behalf of consuming apps.
2. `SatelliteNetworkMonitor` selects only a current Android `Network` with both `TRANSPORT_SATELLITE` and `NET_CAPABILITY_INTERNET`. It does not require `NET_CAPABILITY_VALIDATED`, which may not be set on restricted satellite networks.
3. The callback request removes `NET_CAPABILITY_NOT_BANDWIDTH_CONSTRAINED` (capability 37) so constrained NTN networks are not excluded by the default request.
4. `SatelliteOnlyHttpConnectionFactory` obtains a fresh network for each HTTPS request and calls `Network.openConnection(URL)`. It never calls the process-default `URL.openConnection()`.
5. The application injects this factory into its shared `ApiClient` and into all runtime HTTP paths: transport delivery, receiver-capability lookup and reconciliation.
6. If the network is absent or lost before connection establishment, the factory throws `NoRouteToHostException("SATELLITE_NETWORK_UNAVAILABLE")`. The messenger worker retains a queued message; it does not try another bearer or mislabel a pre-connectivity failure as a sent message.
7. The runtime advertises its HTTP adapter as `SATELLITE_IP`, and not generic Internet reachability.

The Android chat is text-only, limits outbound message text to the existing application contract, avoids persistent sockets, and polls the selected conversation every 60 seconds only while the Activity is resumed. Sending is event-driven. There is no continuous five-second satellite polling in the foreground or background.

## What satellite-only means — and does not mean

It means that **app-originated HTTP requests from the native Android app are bound to a Network explicitly identified by Android as satellite**. A normal HTTPS backend can then relay messages; Zungun does not need to invent a radio protocol.

It does not mean:
- all Android versions, phones or carriers expose this network;
- SMS-only satellite service provides general IP access;
- a provider that maps direct-to-cell service to ordinary `TRANSPORT_CELLULAR` will pass this strict route check;
- an IP route proves that the remote recipient received or read a message;
- the PWA is satellite-capable;
- emulator/CI success proves coverage, subscription, modem operation or two-device delivery.

## External prerequisites / known blockers

Before this can be called operational, select and verify:
- exact device, modem/baseband, OEM firmware and Android build;
- carrier/NTN provider, supported country and satellite plan;
- app allowlisting and system entitlement for **IP data**, not SMS-only messaging;
- backend relay availability through that satellite IP service;
- regional service terms, payload, rate, quota and cost limits;
- two supported endpoints and an authorized end-to-end test.

Regional examples show why the country/provider layer matters. NTT DOCOMO's 2026 Starlink Direct service only permits selected satellite-optimized apps and supported devices/plans; Brazil's ANATEL extended a D2D experimental pilot; Argentina's ENACOM resolution for satellite Internet is not a handset D2D IP entitlement or a Zungun carrier agreement.

## Verification status

- **CI-verifiable:** Kotlin compilation, deterministic route/factory tests, runtime connection-factory injection, and app manifest/configuration wiring.
- **Not verified here:** real handset support, provider entitlement, satellite attach, live IP traffic, regional availability, real recipient delivery, costs, emergency certification.
- **Current implementation label:** `IMPLEMENTED_NOT_HARDWARE_TESTED` only after the satellite-only PR's CI passes. Until then the branch remains a draft under review.

Do not call this a production satellite messenger until a supported provider/device/region and a real test with terrestrial Wi-Fi and cellular unavailable prove the complete path.
