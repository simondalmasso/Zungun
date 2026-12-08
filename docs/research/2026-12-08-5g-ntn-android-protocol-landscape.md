# Global 5G-NTN / direct-to-device landscape for Zungun Android

**Research snapshot:** 2026-12-08  
**Scope:** public Android app networking, 3GPP/ITU satellite radio standards, device entitlement, carrier deployments, and regional authorization.  
**Conclusion:** a globally standardized satellite radio access family exists; a universal app-layer chat protocol or universal third-party Android satellite API does not.

## Executive finding

The relevant international radio standard is **5G-NTN**, developed by 3GPP from Release 17 onward and specified by ITU-R Recommendation **M.2177-0 (02/2026)** for satellite IMT-2020 radio interfaces. It includes NR-NTN and satellite IoT technologies. This is a radio/network standard, not an application messaging protocol.

For an ordinary Android application, the practical public API route is to use a satellite IP `Network` that the supported handset, modem, Android build and carrier expose through `ConnectivityManager`. The app opts in to constrained satellite data and binds every request to that exact Android `Network`. A backend may still be an ordinary HTTPS relay, but the handset-to-relay bearer must be the satellite IP route.

The alternative `SatelliteManager.sendDatagram` / telephony stack is not a general app API. It is a system/OEM integration path and cannot be assumed available to an ordinary third-party Play app.

**No universal protocol was found that lets an arbitrary app send arbitrary chat messages from every Android phone through every D2D satellite service.** The global standards work solves the radio and network interoperability layers; operators still control device compatibility, entitlement, spectrum, app access, region and service model.

## Standards stack — what each standard actually solves

| Layer | Standard / mechanism | What it provides | What it does not provide |
|---|---|---|---|
| Satellite radio | 3GPP 5G-NTN, NR-NTN and IoT-NTN (Release 17+) | Radio access, timing, mobility and NTN adaptation for supported network/device pairs | An app-level chat protocol or service entitlement for a particular user |
| IMT-2020 satellite radio | ITU-R M.2177-0 (02/2026) | Detailed satellite radio interface specifications for IMT-2020 | A public Android API for arbitrary third-party apps |
| Android platform | AOSP Telephony satellite framework, `ISatellite` HAL and `SatelliteManager` | Modem/OEM integration, service state, supported messaging/data paths and platform routing | Universal hardware or carrier support |
| Android app routing | `NetworkCapabilities.TRANSPORT_SATELLITE`, `Network.openConnection(URL)`, constrained-network manifest opt-in | Identify and bind app traffic to an OS-exposed satellite IP bearer | Creating a bearer when the modem/carrier do not expose one |
| Operator authorization | GSMA TS.43 service entitlement | Device/service entitlement and configuration exchange with the operator | A common user-to-user chat wire protocol |
| App messaging | Zungun operation/message IDs, encrypted payloads, receiver idempotency and receipts | Application identity, queueing, deduplication, reconciliation and delivery evidence | RF access, satellite capacity, coverage or carrier authorization |

### Standards and technical sources

- ITU-R Recommendation M.2177-0: https://www.itu.int/rec/R-REC-M.2177-0-202602-I/en
  - Approved 2026-02-22 and in force.
  - Official page offers English, Chinese, Spanish and French versions. The Spanish and French pages confirm the same approval date and status:
    - https://www.itu.int/rec/R-REC-M.2177-0-202602-I/es
    - https://www.itu.int/rec/R-REC-M.2177-0-202602-I/fr
  - The recommendation states that the satellite IMT-2020 radio interface known as 5G-NTN is based on 3GPP NR-NTN and Release 17 onward.
- 3GPP Release 19 NR-NTN work:
  - https://portal.3gpp.org/DesktopModules/CRs/CrDetails.aspx?CrId=584246
  - https://www.gsma.com/solutions-and-impact/technologies/networks/networks/keysight-and-samsung-validate-3gpp-release-19-nr-ntn-with-s-band-connectivity-milestone/
- GSMA TS.43 v13.0:
  - https://www.gsma.com/get-involved/working-groups/gsma_resources/ts-43-service-entitlement-configuration/
  - The document covers service entitlement/configuration. It is not a chat payload or transport standard.
- GSMA NTN entitlement explainer:
  - https://www.gsma.com/get-involved/working-groups/working-groups/terminal-steering-group-working-groups/taking-entitlement-into-the-skies/

## Android: the implementable path for Zungun

### 1. Constrained satellite IP networks

Android's official developer guidance requires an app to opt into constrained satellite networks using the app-level manifest metadata:

```xml
<meta-data
    android:name="android.telephony.PROPERTY_SATELLITE_DATA_OPTIMIZED"
    android:value="com.zungun.app" />
```

The metadata belongs in the consuming application manifest, not in the reusable `:pocket` library. The app also requires network-state access. Android warns that constrained satellite links have higher latency and lower throughput and recommends burst-oriented communication, small text payloads and reduced network activity.

Official Android guidance:
- https://developer.android.com/develop/connectivity/satellite/constrained-networks
- Spanish version: https://developer.android.com/develop/connectivity/satellite/constrained-networks?hl=es
- AOSP satellite connectivity architecture: https://source.android.com/docs/core/connect/satellite
- Spanish AOSP version: https://source.android.com/docs/core/connect/satellite?hl=es-419
- Android `Network.openConnection(URL)`: https://developer.android.com/reference/android/net/Network#openConnection(java.net.URL)

### 2. Correct network-selection rules

Zungun must not treat GPS/GNSS, a generic `TRANSPORT_CELLULAR`, a satellite terminal's Wi-Fi hotspot, an SMS feature, a satellite map or public satellite telemetry as proof that the Android application has a satellite IP uplink.

The app can attempt a request only when the same currently selected Android `Network` has:
- `TRANSPORT_SATELLITE`;
- `NET_CAPABILITY_INTERNET`;
- a fresh observation;
- a provider/device plan authorized for IP data;
- a configured, authenticated HTTPS relay endpoint.

Do **not** require `NET_CAPABILITY_VALIDATED` as proof of satellite identity; restricted satellite networks may not pass Android's general-purpose validation check.

Android's constrained network example removes `NET_CAPABILITY_NOT_BANDWIDTH_CONSTRAINED` from the default network request. The capability has integer value 37; the app must remove it so a constrained satellite network is not excluded by the default request.

For every outbound request:
1. Select a fresh eligible satellite `Network`.
2. Call `Network.openConnection(URL)` on that object.
3. Disable redirects and do not use a process-default HTTP opener.
4. If the link disappears before a connection is established, fail before socket I/O and keep the operation queued.
5. Never retry the same message on Wi-Fi, terrestrial cellular, another bearer, or the Android default network.

### 3. Why `SatelliteManager.sendDatagram` is not our primary integration

AOSP documents the satellite telephony framework and `ISatellite` HAL as the OEM/modem integration. Low-level datagram transmission is a privileged/system API, gated by a system permission and platform integration. An ordinary app cannot assume it can call this API on stock consumer devices.

Use the OS-exposed satellite IP network when the carrier/device actually exposes one. If the carrier only supplies system messaging, SMS/RCS or an app allow-list, the app must use only the carrier-supported route and must not claim generic satellite IP.

## D2D models — not interchangeable

The market uses at least three materially different service patterns:

1. **3GPP NTN over mobile-satellite spectrum (MSS):** standards-based NTN radio and compatible modem/device support.
2. **Proprietary satellite messaging / MSS:** a provider-specific radio, service and/or application interface, often with very constrained payloads and store-and-forward semantics.
3. **Direct-to-cell using terrestrial mobile spectrum under an MNO partnership:** can work with more conventional handsets, but the handset OS/network may expose the link as ordinary cellular rather than `TRANSPORT_SATELLITE`.

Consequences for Zungun:
- Our strict satellite-IP-only implementation intentionally rejects D2D services that only appear as `TRANSPORT_CELLULAR`.
- A provider-specific SDK or carrier allow-list is a separate integration project and may not satisfy the product's strict definition of satellite-only IP.
- Satellite IoT modems, serial modems and terminals that expose Wi-Fi/Ethernet are separate device classes. A terminal's Wi-Fi is not an Android `TRANSPORT_SATELLITE` network even though its WAN backhaul is satellite.

GSMA overview:
- https://www.gsma.com/connectivity-for-good/spectrum/d2d-momentum-to-accelerate-in-mss-bands/
- Comparison of MSS-band and terrestrial-band D2D: https://www.gsma.com/connectivity-for-good/spectrum/wp-content/uploads/2025/03/Peng-Zhao-D2D-and-the-Satellite-Sector.pdf

## Regional and carrier reality

### Japan — NTT DOCOMO / Starlink Direct

DOCOMO launched Starlink Direct on 2026-04-27. Its published service description lists SMS/RCS/iMessage, location sharing, some file transfer and data communication for **selected compatible apps** on supported devices/plans. Its app documentation requires prior installation/update while on terrestrial 4G/5G or Wi-Fi; unsupported apps may receive some notifications but cannot use normal features. It is not an unrestricted arbitrary-app satellite API.

Official sources (Japanese):
- Launch release: https://www.docomo.ne.jp/info/news_release/2026/04/02_01.html
- Service requirements and compatible apps: https://www.docomo.ne.jp/service/starlink_direct/
- Updated compatibility information: https://www.docomo.ne.jp/area/nwpr/ntn/starlink_direct/

### Brazil — Anatel D2D regulatory pilot

Anatel Ato 10.902 (2026-08-24) extended the temporary experimental regulatory environment for satellite direct-to-device radio-frequency use by 2 years and 6 months from 2026-10-22, pending definitive rules. This shows active D2D experimentation, not universal commercial app availability.

Official Portuguese source:
- https://anttlegis.antt.gov.br/action/ActionDatalegis.php?acao=abrirTextoAto&cod_menu=7739&cod_modulo=422&link=S&numeroAto=00010902&orgao=CD%2FANATEL%2FMCOM&seqAto=000&tipoAto=ATO&valorAno=2026

### Argentina — ENACOM Resolution 607/2026

ENACOM Resolution 607/2026 grants Hispasat Argentina a TIC services licence and records low-Earth-orbit satellite data transmission services. It explicitly says spectrum availability is not guaranteed by that licence and that use depends on a satellite system provided by a registered satellite facilities operator. This is not proof that a particular Android handset, MNO or Zungun has D2D IP entitlement.

Official Spanish source:
- https://www.boletinoficial.gob.ar/detalleAviso/primera/344779/20260722?busqueda=1

## Multilingual source coverage and research scope

The source review deliberately included standards, developer/platform documentation, carrier pages and regulatory material across English, Spanish, French, Japanese and Portuguese, plus Chinese-language availability in the ITU recommendation catalogue. Searches also used technical terminology from German, Russian, Arabic and Turkish to catch alternative naming for non-terrestrial networks, direct-to-device, satellite data and entitlement.

The ITU M.2177-0 catalogue explicitly lists English, Chinese, Spanish and French releases. Japanese DOCOMO documentation supplies a carrier-level view; Portuguese Anatel documentation supplies a regional regulatory view; Spanish ENACOM documentation supplies the local Argentine licensing distinction.

This is a documented multilingual review of official primary sources and standards, not a claim that every national regulator, carrier contract or commercial API worldwide has been exhaustively enumerated.

## Zungun engineering decision

**Selected architecture:** native Android app + Android-exposed satellite IP `Network` + strict per-request `Network.openConnection(URL)` + existing Zungun HTTPS relay + existing operation IDs, encrypted envelopes, receiver idempotency, reconciliation and signed delivery evidence.

**Not selected as a generic solution:** direct use of privileged `SatelliteManager.sendDatagram`; SMS/RCS-only carrier APIs; Internet-over-satellite hotspot Wi-Fi; Wi-Fi Direct/Meshtastic; satellite IoT modem drivers; public satellite telemetry.

Why: the existing Zungun backend can remain the message relay; the essential change is to guarantee that app-originated traffic can only leave through the OS-provided satellite IP network. The app must remain offline/queued when that network does not exist.

### Release gates

Before claiming the application communicates by satellite:
- verify the exact device model, modem/baseband, OEM firmware, Android build and platform feature;
- verify provider, supported country/region, spectrum/service plan and IP-data entitlement (not SMS-only);
- verify any app allow-listing, APN, entitlement server and policy requirements;
- verify the service exposes Android `TRANSPORT_SATELLITE` and `NET_CAPABILITY_INTERNET`;
- test two supported endpoints with terrestrial Wi-Fi and cellular data unavailable;
- record radio/network state, provider transaction IDs, relay acceptance, recipient durable receipt and actual recipient ACK separately;
- measure payload size, throughput, latency, retry/billing behavior and background/power constraints.

**Evidence label until those gates pass:** `IMPLEMENTED_NOT_HARDWARE_TESTED`. CI proves code paths and compilation only; it does not prove a satellite, carrier, device entitlement, regional coverage, live delivery or emergency certification.

## Source index

All links are official standards-body, Android, carrier or regulator pages unless noted:
- ITU-R M.2177-0 (2026): https://www.itu.int/rec/R-REC-M.2177-0-202602-I/en
- 3GPP Release 19 NR-NTN verification/interoperability: https://www.gsma.com/solutions-and-impact/technologies/networks/networks/keysight-and-samsung-validate-3gpp-release-19-nr-ntn-with-s-band-connectivity-milestone/
- Android constrained NTN: https://developer.android.com/develop/connectivity/satellite/constrained-networks
- Android AOSP NTN architecture: https://source.android.com/docs/core/connect/satellite
- Android Network-bound URLConnection: https://developer.android.com/reference/android/net/Network#openConnection(java.net.URL)
- GSMA TS.43: https://www.gsma.com/get-involved/working-groups/gsma_resources/ts-43-service-entitlement-configuration/
- GSMA NTN entitlement: https://www.gsma.com/get-involved/working-groups/working-groups/terminal-steering-group-working-groups/taking-entitlement-into-the-skies/
- GSMA D2D spectrum patterns: https://www.gsma.com/connectivity-for-good/spectrum/d2d-momentum-to-accelerate-in-mss-bands/
- DOCOMO Starlink Direct: https://www.docomo.ne.jp/service/starlink_direct/
- Anatel Ato 10.902: https://anttlegis.antt.gov.br/action/ActionDatalegis.php?acao=abrirTextoAto&cod_menu=7739&cod_modulo=422&link=S&numeroAto=00010902&orgao=CD%2FANATEL%2FMCOM&seqAto=000&tipoAto=ATO&valorAno=2026
- ENACOM Resolution 607/2026: https://www.boletinoficial.gob.ar/detalleAviso/primera/344779/20260722?busqueda=1
