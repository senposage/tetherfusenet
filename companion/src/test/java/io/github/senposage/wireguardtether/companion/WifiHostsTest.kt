package io.github.senposage.wireguardtether.companion

import android.app.Application
import android.os.Build
import io.github.senposage.wireguardtether.wireguard.PairingProtocol
import java.net.InetAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.TIRAMISU], application = Application::class, manifest = Config.NONE)
class WifiHostsTest {
  @Test
  fun acceptsTheDefaultPortAndExplicitPortsAcrossTheValidRange() {
    val ip = "192.168.123.234"
    val defaultAddress = checkNotNull(WifiHosts.parsePairingAddress(ip))
    assertEquals(ip, defaultAddress.address.hostAddress)
    assertEquals(PairingProtocol.PAIRING_PORT, defaultAddress.port)
    for (port in listOf(1, 80, 443, 8228, 51821, 65535)) {
      val parsed = checkNotNull(WifiHosts.parsePairingAddress("$ip:$port"))
      assertEquals(defaultAddress.address, parsed.address)
      assertEquals(port, parsed.port)
    }
  }

  @Test
  fun rejectsInvalidAddressesAndPorts() {
    for (input in listOf(
        "192.168.49.1:", "192.168.49.1:0", "192.168.49.1:65536", "192.168.49.1:123456",
        "192.168.49.1:+80", "192.168.49.1:51821:80", "192.168.49.1:abc",
        "192.168.49.256:80", "192.168.49.+1", "192.168.1", "localhost:80",
    )) {
      assertNull(input, WifiHosts.parsePairingAddress(input))
    }
  }

  @Test
  fun checksIpv4SubnetsAtByteAndBitBoundaries() {
    val local = checkNotNull(WifiHosts.parseAddress("192.168.49.129"))
    val sameSubnet = checkNotNull(WifiHosts.parseAddress("192.168.49.254"))
    val otherSubnet = checkNotNull(WifiHosts.parseAddress("192.168.49.126"))
    assertTrue(WifiHosts.isOnSubnet(local, 0, otherSubnet))
    assertTrue(WifiHosts.isOnSubnet(local, 24, otherSubnet))
    assertTrue(WifiHosts.isOnSubnet(local, 25, sameSubnet))
    assertFalse(WifiHosts.isOnSubnet(local, 25, otherSubnet))
    assertTrue(WifiHosts.isOnSubnet(local, 32, local))
    assertFalse(WifiHosts.isOnSubnet(local, 32, sameSubnet))
    assertFalse(WifiHosts.isOnSubnet(InetAddress.getByAddress(ByteArray(16)), 32, sameSubnet))
    assertFalse(WifiHosts.isOnSubnet(local, 33, sameSubnet))
  }
}
