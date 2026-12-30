package io.github.senposage.wireguardtether.wireguard

import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import org.junit.Test

class WireGuardPairingCodeTest {
  @Test
  fun concurrentClaimsAreLimitedAndReissuingRestartsTheLimit() = runTest {
    val codes = listOf("12345678", "87654321").iterator()
    val pairing = WireGuardPairingCode(now = { 0L }, generate = codes::next)
    pairing.issue()
    val attempts = List(10) { async { pairing.claim() } }.awaitAll()

    assertEquals(5, attempts.count { it == "12345678" })
    assertNull(pairing.code.value)
    pairing.issue()
    assertFalse(pairing.isCurrent("12345678"))
    assertTrue(pairing.isCurrent("87654321"))
    assertEquals("87654321", pairing.claim())
  }

  @Test
  fun anExpiredOrClearedCodeCanNoLongerBeClaimed() = runTest {
    var now = 0L
    val pairing = WireGuardPairingCode(now = { now }, generate = { "12345678" })
    pairing.issue()
    now = 300_000L
    pairing.expire()

    assertNull(pairing.claim())
    assertFalse(pairing.isCurrent("12345678"))
    pairing.issue()
    pairing.clear()
    assertNull(pairing.claim())
  }
}
