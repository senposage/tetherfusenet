package io.github.senposage.wireguardtether.companion

import io.github.senposage.wireguardtether.wireguard.ReleaseDiagnostics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class CompanionDiagnosticsTest {
  @Test
  fun companionDiagnosticsUseTypedStateWithoutTheUiErrorText() {
    val status = CompanionVpnService.VpnStatus("Could not reach private-address", true, ReleaseDiagnostics.Tunnel.RETRYING)
    val report = status.diagnostics("1.0.0", 34, true, 1_700_000_000L)
    assertEquals(ReleaseDiagnostics.Tunnel.RETRYING, report.tunnel)
    assertEquals(true, report.alwaysOn)
    assertEquals(1_700_000_000L, report.lastHandshakeSeconds)
    assertFalse(report.render().contains("private-address"))
  }
}
