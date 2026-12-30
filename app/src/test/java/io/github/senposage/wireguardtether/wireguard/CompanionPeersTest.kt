package io.github.senposage.wireguardtether.wireguard

import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import org.junit.Test

class CompanionPeersTest {
  @Test
  fun preservesOriginalPairingAndAllocatesDifferentAddresses() {
    val original = CompanionPeers.decode(listOf("original-key"))
    val existing = original.peers.single()
    val updated = original.add("second-key")
    val reloaded = CompanionPeers.decode(updated.encode())
    val second = reloaded.peers.last()

    assertEquals(existing, reloaded.peers.first())
    assertEquals("10.215.67.3", CompanionAddress.ipv4(existing.slot))
    assertEquals("fd84:36ea:6f51::3", CompanionAddress.ipv6(existing.slot))
    assertNotEquals(CompanionAddress.ipv4(existing.slot), CompanionAddress.ipv4(second.slot))
    assertNotEquals(CompanionAddress.ipv6(existing.slot), CompanionAddress.ipv6(second.slot))
  }

  @Test
  fun removingAPeerReusesItsNumberWithoutReusingItsAddress() {
    val original = CompanionPeers.EMPTY.add("first-key").add("second-key")
    val first = original.peers.first()
    val second = original.peers.last()
    val remaining = CompanionPeers.decode(original.remove(first).encode())
    val updated = remaining.add("third-key")

    assertEquals(listOf(second), remaining.peers)
    assertEquals(second, updated.peers.first())
    assertEquals(second.slot + 1, updated.peers.last().slot)
    assertEquals(first.number, updated.peers.last().number)
  }

  @Test
  fun migratesEarlierNumbersAndFillsSlotTwoAfterRemoval() {
    val earlier = CompanionPeers.decode(listOf("companions-v2:6", "3:first-key", "4:second-key", "5:third-key"))
    val (first, second, third) = earlier.peers
    val updated = CompanionPeers.decode(earlier.remove(second).add("new-key").encode())

    assertEquals(listOf(first, third), updated.peers.take(2))
    val added = updated.peers.last()
    assertEquals(2, added.number)
    assertEquals(6, added.slot)
    assertNotEquals(second.slot, added.slot)
  }
}
