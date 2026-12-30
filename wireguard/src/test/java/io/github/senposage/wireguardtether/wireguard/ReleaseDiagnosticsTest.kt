package io.github.senposage.wireguardtether.wireguard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseDiagnosticsTest {
  @Test
  fun phoneReportsObservedTimesAndStartBlockers() {
    val text =
        ReleaseDiagnostics.Phone(
            version = "1.0.0",
            sdk = 36,
            sharing = ReleaseDiagnostics.Sharing.STOPPED,
            wireGuardEnabled = true,
            bluetoothMode = ReleaseDiagnostics.BluetoothMode.POLLING,
            pollingSeconds = 10,
            lastBluetoothEvent = ReleaseDiagnostics.BluetoothEvent.DISCONNECTED,
            lastBluetoothEventMillis = 1_700_000_000_000L,
            lastWireGuardPacketMillis = 1_700_000_010_000L,
            startBlockers = setOf(ReleaseDiagnostics.StartBlocker.WIFI, ReleaseDiagnostics.StartBlocker.PERMISSION),
        ).render()
    assertTrue(text.contains("Bluetooth monitoring: POLLING (10 s)"))
    assertTrue(text.contains("Last Bluetooth event: DISCONNECTED"))
    assertTrue(text.contains("Last Bluetooth event time: 2023-11-14T22:13:20Z"))
    assertTrue(text.contains("Last authenticated WireGuard packet: 2023-11-14T22:13:30Z"))
    assertTrue(text.contains("Sharing blocked by: PERMISSION, WIFI"))
  }

  @Test
  fun activePhoneDoesNotShowPollingOrStartBlockersInEventMode() {
    val text =
        ReleaseDiagnostics.Phone(
            version = "1.0.0",
            sdk = 37,
            sharing = ReleaseDiagnostics.Sharing.ACTIVE,
            wireGuardEnabled = true,
            bluetoothMode = ReleaseDiagnostics.BluetoothMode.SYSTEM_EVENTS,
            pollingSeconds = 30,
            startBlockers = setOf(ReleaseDiagnostics.StartBlocker.WIFI),
        ).render()
    assertFalse(text.contains("(30 s)"))
    assertFalse(text.contains("Sharing blocked"))
    assertTrue(text.contains("Last authenticated WireGuard packet: none"))
  }

  @Test
  fun companionReportsTimestampAndUnknownAlwaysOn() {
    val diagnostics =
        ReleaseDiagnostics.Companion("1.0.0", 34, true, null, ReleaseDiagnostics.Tunnel.CONNECTED, 1_700_000_000L)
    assertEquals(
        """
        Wire Guard Tether diagnostics (companion)
        App: 1.0.0
        Android API: 34
        Paired: true
        Tunnel: CONNECTED
        Always-on VPN: unknown
        Last WireGuard handshake: 2023-11-14T22:13:20Z
        """.trimIndent(),
        diagnostics.render(),
    )
    assertTrue(diagnostics.copy(lastHandshakeSeconds = 0L).render().endsWith("Last WireGuard handshake: none"))
  }
}
