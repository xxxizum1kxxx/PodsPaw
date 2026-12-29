package com.podspaw

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothProfile
import com.podspaw.data.DiagnosticsLog
import com.podspaw.protocol.BluetoothAacpClient
import com.podspaw.protocol.BluetoothDeviceCandidate
import com.podspaw.protocol.BluetoothEventCoordinator
import com.podspaw.protocol.BoundedConnectionRunner
import com.podspaw.protocol.ProximityReads
import com.podspaw.protocol.isClassicAcl
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
class BluetoothConnectionTriggerTest {

    @Test
    fun leAndMalformedTransportCannotCreateOrDestroyAClassicSession() {
        assertTrue(isClassicAcl(null)) // Android 12
        assertTrue(isClassicAcl(BluetoothDevice.TRANSPORT_BREDR))
        assertFalse(isClassicAcl(BluetoothDevice.TRANSPORT_LE))
        assertFalse(isClassicAcl(BluetoothDevice.TRANSPORT_AUTO))
        assertFalse(isClassicAcl(-1))
    }

    @Test
    fun optingOutStopsNewConnectionsButStillTracksAnExistingReader() {
        val observations = mutableListOf<Set<Int>>()
        val coordinator = BluetoothEventCoordinator(
            isAutoConnectEnabled = { false }, onConnectDevice = { throw AssertionError("unexpected connect") },
            onQueryActiveProfiles = { throw AssertionError("unexpected query") },
            onDisconnectDevice = {}, onProfilesChanged = { _, p -> observations.add(p) },
        )
        val a = BluetoothDeviceCandidate("A", "AirPods", null)
        assertFalse(coordinator.onAclConnected(a))
        fun connected(address: String, reader: String?) = coordinator.onAudioProfileConnectionStateChanged(
            BluetoothProfile.A2DP, BluetoothProfile.STATE_CONNECTED, a.copy(address = address),
            connectedAddress = "a", activeAttemptAddress = reader,
        )
        assertFalse(connected("A", null))
        assertFalse(connected("B", "A"))
        assertTrue(connected("A", "a"))
        assertEquals(listOf(setOf(BluetoothProfile.A2DP)), observations)
        assertTrue(coordinator.onAudioProfileConnectionStateChanged(
            BluetoothProfile.A2DP, BluetoothProfile.STATE_DISCONNECTED, a, connectedAddress = "A",
        ))
        assertTrue(observations.last().isEmpty())
    }

    @Test
    fun repeatedProfileBroadcastsAndTheirForwardedWakesRespectTheSameReadLimit() {
        val reads = ProximityReads()
        var now = 1_000L
        val requests = mutableListOf<String>()
        val links = mutableListOf<Set<Int>>()
        val coordinator = BluetoothEventCoordinator(
            isAutoConnectEnabled = { true }, onConnectDevice = { requests.add("read") },
            onSilentProbeDevice = { requests.add("probe") },
            onDisconnectDevice = {}, onQueryActiveProfiles = {},
            onProfilesChanged = { _, profiles -> links.add(profiles) },
            mayRefreshExistingLink = { reads.allowsRefresh(now) },
        )
        val pair = BluetoothDeviceCandidate("A", "AirPods", null)
        fun connected(profile: Int) {
            assertTrue(coordinator.onAudioProfileConnectionStateChanged(
                profile, BluetoothProfile.STATE_CONNECTED, pair,
            ))
        }
        connected(BluetoothProfile.A2DP)
        for (end in listOf(9_000L, 18_000L, 29_000L)) {
            reads.started(end - 8_000)
            reads.ended(end)
            now = end + 100
            connected(BluetoothProfile.A2DP)
            assertTrue(coordinator.onAclConnected(pair))
        }
        now = 33_000L
        connected(BluetoothProfile.A2DP)
        assertTrue(coordinator.onAclConnected(pair))
        assertEquals(listOf("read"), requests)
        assertEquals(5, links.size)
        // A new calls connection, a genuinely reconnected profile and a fresh classic link
        // after disconnection can all recover without waiting for another screen visit.
        connected(BluetoothProfile.HEADSET)
        connected(BluetoothProfile.HEADSET)
        assertEquals(setOf(BluetoothProfile.HEADSET, BluetoothProfile.A2DP), links.last())
        coordinator.onProfileAbsent("A", BluetoothProfile.A2DP)
        connected(BluetoothProfile.A2DP)
        assertTrue(coordinator.onAclDisconnected("A", "A", null))
        assertTrue(coordinator.onAclConnected(pair))
        assertEquals(listOf("read", "read", "read", "probe"), requests)
    }

    @Test
    fun verifiedProfileDataIsUsedOnlyForTheSelectedReadInThatCallback() {
        val events = mutableListOf<String>()
        val coordinator = BluetoothEventCoordinator(
            isAutoConnectEnabled = { true }, onConnectDevice = { events.add("lookup $it") },
            onDisconnectDevice = {}, onQueryActiveProfiles = {},
            onProfilesChanged = { address, _ -> events.add("connected $address") },
        )
        val pair = BluetoothDeviceCandidate("A", "AirPods", null)
        val other = pair.copy(address = "B")
        assertFalse(coordinator.onProfileConnectedDevices(listOf(pair, other)) { events.add("ambiguous") })
        assertTrue(coordinator.onProfileConnectedDevices(listOf(pair)) { events.add("verified $it") })
        coordinator.onAclConnected(pair)
        assertEquals(listOf("connected A", "verified A", "lookup A"), events)
    }

    @Test
    fun onlyAnAdapterEventMayDisconnectWithoutAnAddress() {
        val disconnected = mutableListOf<String?>()
        val profiles = mutableListOf<Set<Int>>()
        val coordinator = BluetoothEventCoordinator(
            isAutoConnectEnabled = { true }, onConnectDevice = {}, onQueryActiveProfiles = {},
            onDisconnectDevice = { disconnected.add(it) }, onProfilesChanged = { _, p -> profiles.add(p) },
        )
        val pods = BluetoothDeviceCandidate("A", "AirPods", null)
        assertTrue(coordinator.onProfileConnectedDevices(listOf(pods)))
        for (address in listOf(null, "", " ", "B")) {
            assertFalse(coordinator.onAclDisconnected(address, "a", "A"))
        }
        assertFalse(coordinator.onAudioProfileConnectionStateChanged(BluetoothProfile.A2DP, -1, pods))
        assertFalse(coordinator.onAudioProfileConnectionStateChanged(99, BluetoothProfile.STATE_CONNECTED, pods))
        assertTrue(coordinator.onProfileConnectedDevices(listOf(pods), BluetoothProfile.HEADSET))
        assertEquals(setOf(BluetoothProfile.A2DP, BluetoothProfile.HEADSET), profiles.last())
        assertTrue(disconnected.isEmpty())
        coordinator.onAdapterStateChanged(BluetoothAdapter.STATE_OFF)
        assertEquals(listOf<String?>(null), disconnected)
    }

    @Test
    fun verifiedRenamedPodsAndProfileMembershipAreScopedToTheirPairing() {
        val profiles = mutableListOf<Set<Int>>()
        val coordinator = BluetoothEventCoordinator(
            isAutoConnectEnabled = { true }, onConnectDevice = {}, onQueryActiveProfiles = {},
            onDisconnectDevice = {}, onProfilesChanged = { _, p -> profiles.add(p) },
        )
        val pods = BluetoothDeviceCandidate("A", null, null, confirmedPairing = true)
        assertTrue(coordinator.onProfileConnectedDevices(listOf(pods)))
        assertFalse(coordinator.onProfileConnectedDevices(listOf(pods, pods.copy(address = "B"))))
        coordinator.forget("a")
        assertFalse(coordinator.onAclConnected(pods.copy(confirmedPairing = false)))
        assertTrue(coordinator.onProfileConnectedDevices(listOf(pods), BluetoothProfile.HEADSET))
        assertEquals(listOf(setOf(BluetoothProfile.A2DP), setOf(BluetoothProfile.HEADSET)), profiles)
    }

    @Before
    fun setUp() {
        DiagnosticsLog.clear()
    }

    @After
    fun tearDown() {
        DiagnosticsLog.clear()
    }

    @Test
    fun standbyWithNoEventsPerformsZeroAttemptsAndZeroLogsOverTwoMinutes() = runTest {
        var attempts = 0
        val runner = BoundedConnectionRunner(scope = this)

        // Advance 2 full minutes (120,000 ms) of standby with no Bluetooth connection events.
        advanceTimeBy(120_000L)
        runCurrent()

        assertEquals(0, attempts)
        assertFalse(runner.isActiveConnection)
        assertNull(runner.currentAddress)
        assertEquals(0, DiagnosticsLog.lines.value.size)
    }

    @Test
    fun boundedRetryStopsAfterMaxAttemptsWithExponentialBackoffAndStaysIdleForTwoMinutes() = runTest {
        val observedDelays = mutableListOf<Long>()
        val attemptNumbers = mutableListOf<Int>()
        var exhaustedAddress: String? = null
        var exhaustedCount = 0

        val runner = BoundedConnectionRunner(
            scope = this,
            maxAttempts = 4,
            initialBackoffMs = 1_500L,
            maxBackoffMs = 12_000L,
            delayFn = { ms ->
                observedDelays += ms
                kotlinx.coroutines.delay(ms)
            },
            onExhausted = { addr, count ->
                exhaustedAddress = addr
                exhaustedCount = count
                DiagnosticsLog.log("AACP", "Bounded retries exhausted ($count/4) for $addr; staying idle")
            },
        )

        val started = runner.triggerConnect("AA:BB:CC:11:22:33") { attempt ->
            attemptNumbers += attempt
            DiagnosticsLog.log("AACP", "Connect attempt $attempt/4 (AA:BB:CC:11:22:33)")
            false
        }
        assertTrue(started)

        // Advance past the bounded retry window (1500 + 3000 + 6000 = 10,500 ms).
        advanceUntilIdle()

        assertEquals(listOf(1, 2, 3, 4), attemptNumbers)
        assertEquals(listOf(1_500L, 3_000L, 6_000L), observedDelays)
        assertEquals("AA:BB:CC:11:22:33", exhaustedAddress)
        assertEquals(4, exhaustedCount)
        assertFalse(runner.isActiveConnection)
        assertNull(runner.currentAddress)

        val logCountAfterExhaustion = DiagnosticsLog.lines.value.size
        assertEquals(5, logCountAfterExhaustion) // 4 attempts + 1 exhausted entry

        // Verify zero additional L2CAP retries or log entries during a 2-minute standby window.
        advanceTimeBy(120_000L)
        runCurrent()

        assertEquals(4, attemptNumbers.size)
        assertEquals(logCountAfterExhaustion, DiagnosticsLog.lines.value.size)
    }

    @Test
    fun bareAclConnectedStartsSilentProbeAndQueriesProfilesWithoutVisibleConnect() = runTest {
        var visibleConnectCalls = 0
        var silentProbeCalls = 0
        var profileQueries = 0
        val coordinator = BluetoothEventCoordinator(
            isAutoConnectEnabled = { true },
            onConnectDevice = { visibleConnectCalls++ },
            onSilentProbeDevice = { silentProbeCalls++ },
            onDisconnectDevice = {},
            onQueryActiveProfiles = { profileQueries++ },
        )

        val airPods = BluetoothDeviceCandidate(
            address = "aa:bb:cc:dd:ee:ff",
            name = "AirPods Pro",
            uuids = listOf(BluetoothAacpClient.APPLE_AAP_UUID),
        )

        // Bare BR/EDR ACL starts a silent background probe + profile query, never a visible connect.
        assertTrue(coordinator.onAclConnected(airPods))
        assertEquals(1, silentProbeCalls)
        assertEquals(1, profileQueries)
        assertEquals(0, visibleConnectCalls)
    }

    @Test
    fun concurrentA2dpAndHeadsetProfileTriggersAreDeduplicatedAndDisconnectOnlyAfterLastProfile() = runTest {
        val sessionGate = CompletableDeferred<Unit>()
        var attemptCalls = 0
        val disconnectedEvents = mutableListOf<String?>()
        val runner = BoundedConnectionRunner(scope = this)

        val coordinator = BluetoothEventCoordinator(
            isAutoConnectEnabled = { true },
            onConnectDevice = { addr ->
                runner.triggerConnect(addr) {
                    attemptCalls++
                    sessionGate.await()
                    true
                }
            },
            onDisconnectDevice = { addr ->
                disconnectedEvents += addr
                runner.cancel(addr)
            },
            onQueryActiveProfiles = {},
        )

        val airPods = BluetoothDeviceCandidate(
            address = "aa:bb:cc:dd:ee:ff",
            name = "AirPods Pro",
            uuids = listOf(BluetoothAacpClient.APPLE_AAP_UUID),
        )

        // Simultaneous A2DP and HEADSET STATE_CONNECTED for the same address (different casing).
        assertTrue(
            coordinator.onAudioProfileConnectionStateChanged(
                profile = BluetoothProfile.A2DP,
                state = BluetoothProfile.STATE_CONNECTED,
                candidate = airPods,
            ),
        )
        runCurrent()
        assertEquals(1, attemptCalls)
        assertTrue(runner.isActiveConnection)

        assertTrue(
            coordinator.onAudioProfileConnectionStateChanged(
                profile = BluetoothProfile.HEADSET,
                state = BluetoothProfile.STATE_CONNECTED,
                candidate = airPods.copy(address = "AA:BB:CC:DD:EE:FF"),
            ),
        )
        runCurrent()

        // Deduplicated: still only 1 L2CAP socket attempt in flight.
        assertEquals(1, attemptCalls)

        // Disconnecting A2DP while HEADSET remains connected keeps the session alive.
        assertFalse(
            coordinator.onAudioProfileConnectionStateChanged(
                profile = BluetoothProfile.A2DP,
                state = BluetoothProfile.STATE_DISCONNECTED,
                candidate = airPods,
                connectedAddress = "AA:BB:CC:DD:EE:FF",
                activeAttemptAddress = runner.currentAddress,
            ),
        )
        assertTrue(disconnectedEvents.isEmpty())
        assertTrue(runner.isActiveConnection)

        // Disconnecting the last remaining profile (HEADSET) tears down the session immediately.
        assertTrue(
            coordinator.onAudioProfileConnectionStateChanged(
                profile = BluetoothProfile.HEADSET,
                state = BluetoothProfile.STATE_DISCONNECTED,
                candidate = airPods,
                connectedAddress = "AA:BB:CC:DD:EE:FF",
                activeAttemptAddress = runner.currentAddress,
            ),
        )
        assertEquals(listOf("aa:bb:cc:dd:ee:ff"), disconnectedEvents)
        assertFalse(runner.isActiveConnection)

        sessionGate.complete(Unit)
        advanceUntilIdle()
        assertEquals(1, attemptCalls)

        advanceTimeBy(120_000L)
        runCurrent()
        assertEquals(1, attemptCalls)
    }

    @Test
    fun establishedSessionDropDoesNotRestartPolling() = runTest {
        var attemptCalls = 0
        val runner = BoundedConnectionRunner(scope = this)

        runner.triggerConnect("11:22:33:44:55:66") {
            attemptCalls++
            // Returns true to indicate the L2CAP session was established before closing.
            true
        }

        advanceUntilIdle()
        advanceTimeBy(120_000L)
        runCurrent()

        assertEquals(1, attemptCalls)
        assertFalse(runner.isActiveConnection)
        assertNull(runner.currentAddress)
    }

    @Test
    fun airPodsPredicateMatchesUuidOrNameAndRejectsUnrelatedDevices() {
        val randomUuid = UUID.fromString("0000110b-0000-1000-8000-00805f9b34fb")

        // Matches by APPLE_AAP_UUID even with custom renamed device.
        assertTrue(
            BluetoothAacpClient.isAirPodsCandidate(
                name = "My Custom Headphones",
                uuids = listOf(randomUuid, BluetoothAacpClient.APPLE_AAP_UUID),
            ),
        )

        // Matches by case-insensitive "AirPods" name even without UUIDs.
        assertTrue(
            BluetoothAacpClient.isAirPodsCandidate(
                name = "Alex's airpods max",
                uuids = null,
            ),
        )

        // Rejects unrelated Bluetooth peripherals.
        assertFalse(
            BluetoothAacpClient.isAirPodsCandidate(
                name = "Galaxy Watch 7",
                uuids = listOf(randomUuid),
            ),
        )
        assertFalse(
            BluetoothAacpClient.isAirPodsCandidate(
                name = "Keychron K2",
                uuids = emptyList(),
            ),
        )
        assertFalse(
            BluetoothAacpClient.isAirPodsCandidate(
                name = null,
                uuids = null,
            ),
        )
    }

    @Test
    fun aclDisconnectedCancelsActiveRetriesAndIgnoresUnrelatedDevices() = runTest {
        var attemptCalls = 0
        val runner = BoundedConnectionRunner(scope = this)
        val disconnectedEvents = mutableListOf<String?>()

        val coordinator = BluetoothEventCoordinator(
            isAutoConnectEnabled = { true },
            onConnectDevice = { addr ->
                runner.triggerConnect(addr) {
                    attemptCalls++
                    false // Fail attempt 1 so runner enters backoff delay.
                }
            },
            onDisconnectDevice = { addr ->
                disconnectedEvents += addr
                runner.cancel(addr)
            },
            onQueryActiveProfiles = {},
        )

        val airPods = BluetoothDeviceCandidate(
            address = "AA:BB:CC:00:00:01",
            name = "AirPods Pro 2",
            uuids = listOf(BluetoothAacpClient.APPLE_AAP_UUID),
        )

        coordinator.onAudioProfileConnectionStateChanged(
            profile = BluetoothProfile.A2DP,
            state = BluetoothProfile.STATE_CONNECTED,
            candidate = airPods,
        )
        runCurrent()
        assertEquals(1, attemptCalls)
        assertTrue(runner.isActiveConnection)

        // Unrelated device disconnect must NOT cancel AirPods retries.
        val unrelatedHandled = coordinator.onAclDisconnected(
            deviceAddress = "FF:EE:DD:CC:BB:AA",
            connectedAddress = null,
            activeAttemptAddress = runner.currentAddress,
        )
        assertFalse(unrelatedHandled)
        assertTrue(runner.isActiveConnection)
        assertTrue(disconnectedEvents.isEmpty())

        // AirPods ACL disconnect must immediately cancel pending retries and stay idle.
        val airPodsHandled = coordinator.onAclDisconnected(
            deviceAddress = "aa:bb:cc:00:00:01",
            connectedAddress = null,
            activeAttemptAddress = runner.currentAddress,
        )
        assertTrue(airPodsHandled)
        assertFalse(runner.isActiveConnection)
        assertEquals(listOf("aa:bb:cc:00:00:01"), disconnectedEvents)

        // Advance 2 minutes and verify zero further attempts occur.
        advanceTimeBy(120_000L)
        runCurrent()
        assertEquals(1, attemptCalls)
    }

    @Test
    fun adapterTurningOffAndOffCancelRetriesAndAdapterOnQueriesProfiles() = runTest {
        var attemptCalls = 0
        var profileQueries = 0
        var disconnectCalls = 0
        var autoConnect = true
        val runner = BoundedConnectionRunner(scope = this)

        val coordinator = BluetoothEventCoordinator(
            isAutoConnectEnabled = { autoConnect },
            onConnectDevice = { addr ->
                runner.triggerConnect(addr) {
                    attemptCalls++
                    false
                }
            },
            onDisconnectDevice = { addr ->
                disconnectCalls++
                runner.cancel(addr)
            },
            onQueryActiveProfiles = { profileQueries++ },
        )

        // Start a retry sequence, then turn Bluetooth off.
        coordinator.onAudioProfileConnectionStateChanged(
            profile = BluetoothProfile.A2DP,
            state = BluetoothProfile.STATE_CONNECTED,
            candidate = BluetoothDeviceCandidate("AA:11:22:33:44:55", "AirPods 4", null),
        )
        runCurrent()
        assertEquals(1, attemptCalls)
        assertTrue(runner.isActiveConnection)

        coordinator.onAdapterStateChanged(BluetoothAdapter.STATE_TURNING_OFF)
        assertFalse(runner.isActiveConnection)
        assertEquals(1, disconnectCalls)

        coordinator.onAdapterStateChanged(BluetoothAdapter.STATE_OFF)
        assertEquals(2, disconnectCalls)

        // Advance 2 minutes: zero retries while BT is off.
        advanceTimeBy(120_000L)
        runCurrent()
        assertEquals(1, attemptCalls)

        // Turning BT back on queries active profiles when autoConnect is enabled.
        coordinator.onAdapterStateChanged(BluetoothAdapter.STATE_ON)
        assertEquals(1, profileQueries)

        // When autoConnect is disabled, STATE_ON and profile results do not trigger connections.
        autoConnect = false
        coordinator.onAdapterStateChanged(BluetoothAdapter.STATE_ON)
        assertEquals(1, profileQueries)
        assertFalse(
            coordinator.onProfileConnectedDevices(
                listOf(BluetoothDeviceCandidate("AA:11:22:33:44:55", "AirPods 4", null)),
            ),
        )
    }

    @Test
    fun profileProxyDetectionConnectsAlreadyConnectedAirPodsOnceAcrossA2dpAndHeadset() = runTest {
        val sessionGate = CompletableDeferred<Unit>()
        var attemptCalls = 0
        val runner = BoundedConnectionRunner(scope = this)

        val coordinator = BluetoothEventCoordinator(
            isAutoConnectEnabled = { true },
            onConnectDevice = { addr ->
                runner.triggerConnect(addr) {
                    attemptCalls++
                    sessionGate.await()
                    true
                }
            },
            onDisconnectDevice = { addr -> runner.cancel(addr) },
            onQueryActiveProfiles = {},
        )

        val nonAirPods = BluetoothDeviceCandidate("00:11:22:33:44:55", "Car Audio", null)
        val airPods = BluetoothDeviceCandidate(
            address = "66:77:88:99:AA:BB",
            name = "AirPods Pro 2",
            uuids = listOf(BluetoothAacpClient.APPLE_AAP_UUID),
        )

        // A2DP proxy returns Car Audio + AirPods -> connects AirPods.
        assertTrue(coordinator.onProfileConnectedDevices(listOf(nonAirPods, airPods), BluetoothProfile.A2DP))
        runCurrent()
        assertEquals(1, attemptCalls)

        // Headset proxy also returns the same AirPods -> deduplicated.
        assertTrue(coordinator.onProfileConnectedDevices(listOf(airPods), BluetoothProfile.HEADSET))
        runCurrent()
        assertEquals(1, attemptCalls)

        sessionGate.complete(Unit)
        advanceUntilIdle()
    }
}
