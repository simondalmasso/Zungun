# Android Satellite-Only Communication Implementation Plan

> **For agentic workers:** Use the host's available task-by-task implementation workflow. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Make every production network operation initiated by the native Zungun Android app use an Android network explicitly identified as satellite, with no terrestrial or default-network fallback.

**Architecture:** Keep the satellite radio/network selection in the existing `:pocket` Android library and pass a narrow HTTP connection factory into the application API and the existing delivery runtime. The factory must obtain a fresh Android `Network` whose capabilities include `TRANSPORT_SATELLITE` and `NET_CAPABILITY_INTERNET`, then open the URL through that exact `Network`; if it is absent, fail before any socket is opened. Preserve Zungun's outbox, idempotency, and delivery-state semantics, and keep the production PWA explicitly outside the satellite-only claim.

**Tech Stack:** Kotlin, Android ConnectivityManager/Network, Android Gradle modules, WorkManager, JUnit 4, GitHub Actions.

## Global Constraints

- Work only on this feature branch. Do not merge, deploy, rewrite default-branch history, or touch the user's PC or phone.
- No app-originated HTTP(S) operation may fall back to the process default network, Wi-Fi, or terrestrial cellular.
- A route is eligible only when Android exposes both `TRANSPORT_SATELLITE` and `NET_CAPABILITY_INTERNET`; do not require `NET_CAPABILITY_VALIDATED`, because constrained satellite networks may not pass general validation.
- Network selection must be fresh for each request. Never cache a `Network` across link loss and never retry the same request through another bearer.
- A missing satellite route is proven pre-connectivity failure, not an ambiguous send. Preserve the queued message and report a satellite-unavailable state.
- Do not treat GPS/GNSS, SMS over terrestrial cellular, a Wi-Fi connection to a satellite terminal, generic cellular transport, or satellite backhaul as Android `TRANSPORT_SATELLITE`.
- Do not call privileged `SatelliteManager.sendDatagram` APIs or request system-only permissions from an ordinary app.
- The manifest metadata `android.telephony.PROPERTY_SATELLITE_DATA_OPTIMIZED` belongs in the consuming application, not the `:pocket` library.
- CI proves static contracts and compilation only. No carrier entitlement, RF link, real device, two-device delivery, regional availability, or production sat service is proven by emulator/CI.

---

### Task 1: Satellite-aware network discovery and bound HTTP factory

**Files:**
- Modify: `android/pocket/src/main/java/com/zungun/pocket/transport/SatelliteNetworkMonitor.kt`
- Modify: `android/pocket/src/main/java/com/zungun/pocket/transport/SatelliteOnlyRoutePolicy.kt` only if tests show a mismatch in route age/API boundaries.
- Create: `android/pocket/src/main/java/com/zungun/pocket/transport/SatelliteOnlyHttpConnectionFactory.kt`
- Create: `android/pocket/src/test/java/com/zungun/pocket/transport/SatelliteOnlyHttpConnectionFactoryTest.kt`
- Modify: `android/pocket/src/test/java/com/zungun/pocket/transport/SatelliteOnlyRoutePolicyTest.kt`

**Interfaces:**
- Consumes: current `SatelliteNetworkMonitor`, `SatelliteRouteSnapshot`, `ProviderDataEntitlement`, and Android `Network`.
- Produces: `SatelliteOnlyHttpConnectionFactory.open(URL): HttpURLConnection`, which obtains a fresh eligible satellite network for each invocation and calls `Network.openConnection(URL)`.
- Produces: a clear `NoRouteToHostException("SATELLITE_NETWORK_UNAVAILABLE")` when no eligible satellite network exists. It must never call `URL.openConnection()`.

- [ ] **Step 1: Add failing tests**
  - Add a fake provider with no satellite network and assert `open(URL)` raises `NoRouteToHostException` with `SATELLITE_NETWORK_UNAVAILABLE`.
  - Add a fake bound-network provider and assert the factory delegates the exact URL to that provider exactly once and returns its connection.
  - Add a failure case where the bound provider throws; assert the failure propagates and there is no second/default connection attempt.
  - Add a request-callback contract check that the network request removes `NET_CAPABILITY_NOT_BANDWIDTH_CONSTRAINED`, because Android's default NetworkRequest otherwise excludes constrained NTN links.

- [ ] **Step 2: Verify expected red**
  - Run: `android/gradle/bootstrap-gradle.sh -p android --no-daemon :pocket:testDebugUnitTest`
  - Expected: new symbols/tests are missing or fail on the asserted satellite-bound behavior; record the precise failure before implementation.

- [ ] **Step 3: Implement the minimum behavior**
  - Expose a fresh satellite `Network` only when API support is present and current capabilities include `TRANSPORT_SATELLITE` plus `NET_CAPABILITY_INTERNET`.
  - Do not require `NET_CAPABILITY_VALIDATED`.
  - Register the satellite callback with `NET_CAPABILITY_NOT_BANDWIDTH_CONSTRAINED` removed so constrained networks are not silently filtered out.
  - Open every URL with `Network.openConnection(URL)` and fail with `NoRouteToHostException` before network I/O when no satellite bearer is eligible.

- [ ] **Step 4: Verify focused pass**
  - Run: `android/gradle/bootstrap-gradle.sh -p android --no-daemon :pocket:testDebugUnitTest`
  - Expected: all satellite policy and connection-factory unit tests pass.

---

### Task 2: Bind every native chat HTTP call to the satellite network

**Files:**
- Modify: `android/app/src/main/java/com/zungun/app/ApiClient.kt`
- Modify: `android/app/src/main/java/com/zungun/app/ZungunApplication.kt`
- Modify: `android/app/src/main/java/com/zungun/app/MessengerClient.kt`
- Modify: `android/app/src/main/java/com/zungun/app/MessengerSendWorker.kt`
- Modify: `android/runtime/src/main/java/com/zungun/runtime/network/DeliveryConfiguration.kt`
- Modify: `android/runtime/src/main/java/com/zungun/runtime/network/ReceiverTransportClient.kt`
- Modify: `android/runtime/src/main/java/com/zungun/runtime/network/ReceiverCapabilities.kt`
- Modify: `android/runtime/src/main/java/com/zungun/runtime/network/ReceiverReconciliationClient.kt`
- Modify: `android/app/build.gradle.kts`
- Modify: `android/app/src/main/AndroidManifest.xml`
- Create: `android/app/src/test/java/com/zungun/app/SatelliteOnlyApiPolicyTest.kt`

**Interfaces:**
- Consumes: the new satellite-only HTTP factory and existing app-scoped `ApiClient`.
- Produces: one application-scoped `ApiClient` shared by account, conversation, history, ACK, send, and message reconciliation code.
- Produces: an optional HTTP connection factory on `ReceiverConfiguration`; app production supplies the strict satellite factory to all three runtime HTTP clients. Other runtime consumers retain the current default behavior when no factory is provided.
- Produces: no-satellite handling that leaves an outbound message queued and returns retryable/not-sent; it must not mark the message `UNKNOWN` merely because no satellite route exists.

- [ ] **Step 1: Add failing tests**
  - Test that the app API uses the injected connection factory for a request.
  - Test that no satellite provider means no connection factory invocation and returns a deterministic pre-connectivity error.
  - Test the runtime's HTTP client uses the injected factory, including capability discovery and reconciliation, not only primary POST.
  - Test that the no-route exception maps to `RetryableNotSent`, not `AmbiguousFailure`.
  - Search all `ApiClient` constructors and all `HttpURLConnection` creation sites; no production chat/field path may retain a default-network opener.

- [ ] **Step 2: Verify expected red**
  - Run: `android/gradle/bootstrap-gradle.sh -p android --no-daemon :app:testDebugUnitTest :runtime:testDebugUnitTest`
  - Expected: injected factory and no-route behavior tests fail before implementation; record the exact failure.

- [ ] **Step 3: Implement the minimum behavior**
  - Give `ApiClient` an injected URL-to-`HttpURLConnection` opener; keep a default only for isolated legacy test construction, never for the application-scoped production instance.
  - Initialise the satellite monitor and factory once in `ZungunApplication`, then share that strict API instance with `MessengerClient` and `MessengerSendWorker`.
  - Append a connection-factory parameter to `ReceiverConfiguration` and use it in the primary transport, receiver capability discovery, and reconciliation clients.
  - In the app runtime provider, configure all receiver HTTP operations with the same strict satellite factory.
  - Convert no-satellite-route errors to `RetryableNotSent` in the runtime and preserve local queue state in the messenger worker.
  - Add the `:pocket` dependency to the Android app.
  - Add app-level `ACCESS_NETWORK_STATE` and the satellite-optimised manifest metadata with the exact application ID. Do not add privileged system permissions.
  - Keep redirects disabled and keep every request tied to the same selected `Network`.

- [ ] **Step 4: Verify focused pass**
  - Run: `android/gradle/bootstrap-gradle.sh -p android --no-daemon :pocket:testDebugUnitTest :runtime:testDebugUnitTest :app:testDebugUnitTest`
  - Expected: affected module unit tests pass; the app builds using the new module and strict transport factory.

---

### Task 3: Satellite-only user contract and release evidence

**Files:**
- Modify: `android/app/src/main/java/com/zungun/app/MainActivity.kt`
- Modify: `docs/guides/pocket-satellite-router.md`
- Modify: `.github/workflows/atm-zungun-worker-qualification.yml`
- Modify: `cloudflare/public/chat/README.md` only to keep the boundary explicit if the native-only scope requires wording clarification.

**Interfaces:**
- Consumes: the app's `SatelliteNetworkMonitor`, the shared strict API, and existing queued message state.
- Produces: a visible Android status distinguishing `SATELLITE AVAILABLE`, `SATELLITE UNAVAILABLE`, and `SATELLITE DATA NOT VERIFIED`; it must never display generic Internet connectivity as sat connectivity.
- Produces: CI coverage for `:pocket`, `:runtime`, and `:app`; CI does not claim hardware evidence.

- [ ] **Step 1: Add failing tests**
  - Add state tests for satellite unavailable, satellite present but provider entitlement unknown, and fresh satellite network available.
  - Add a source/contract test that app manifest declares satellite optimisation and runtime production configuration injects the no-fallback factory.
  - Add a test or deterministic assertion that PWA documentation does not claim satellite communication.

- [ ] **Step 2: Verify expected red**
  - Run focused Android module tests and the repository's route/docs contract tests; record the expected failing assertion.

- [ ] **Step 3: Implement the user contract**
  - Display a truthful satellite state and explain that messages remain queued when no eligible satellite IP bearer is exposed.
  - Keep account creation and sync blocked until satellite path is available; do not silently fall back.
  - Document carrier/device/region/service entitlement as prerequisites, constrained-link payload limits, burst-based messaging, and the difference between IP-NTN and SMS-only satellite.
  - Extend the Android CI task list to run `:pocket:testDebugUnitTest`, `:runtime:testDebugUnitTest`, `:app:testDebugUnitTest`, and `:app:assembleDebug`.

- [ ] **Step 4: Verify focused and integration pass**
  - Run: `android/gradle/bootstrap-gradle.sh -p android --no-daemon :pocket:testDebugUnitTest :runtime:testDebugUnitTest :app:testDebugUnitTest :app:assembleDebug`
  - Run: the repository's public route/docs contract and full qualification workflow.
  - Expected: all selected modules compile and tests pass; the feature PR remains unmerged and undeployed pending real-device/provider validation.

## Unresolved external prerequisites

- A specific Android handset, modem, Android/OEM build, carrier, NTN provider, regional service plan, and app allowlist must be chosen and verified before any live bearer can be claimed.
- A production-eligible satellite IP service (not merely SMS-over-satellite) and approved relay/backend must be provisioned.
- Real device testing with terrestrial Wi-Fi/cellular unavailable and two independently supported endpoints is required before `HARDWARE_VERIFIED` or `PRODUCTION_VERIFIED`.
- The current Argentine regulatory permission for fixed satellite Internet is not evidence that this app's handset/carrier has a direct-to-device NTN IP service.
