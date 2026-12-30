package io.github.senposage.wireguardtether.companion

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.os.Build
import io.github.senposage.wireguardtether.wireguard.LocalDeviceName
import io.github.senposage.wireguardtether.wireguard.PairingProtocol
import io.github.senposage.wireguardtether.wireguard.WireGuardNative
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
internal class WifiHosts @Inject constructor(context: Context) {
  val connectivity = checkNotNull(context.getSystemService(ConnectivityManager::class.java))
  private val wifi = context.applicationContext.getSystemService(WifiManager::class.java)
  private val deviceName by lazy { LocalDeviceName.read(context) }

  class Enrollment(
      val certificate: ByteArray,
      val serverKey: String,
      val address: Inet4Address,
      val companionSlot: Int,
      val phoneName: String? = null,
      val pairingPort: Int = PairingProtocol.PAIRING_PORT,
  )

  data class Host(val network: Network, val address: Inet4Address, val pairingPort: Int) {
    val endpoint: String
      get() = "${address.hostAddress}:${WireGuardNative.TUNNEL_PORT}"

    fun probe(ssl: SSLContext, publicKey: String): String? =
        connect(ssl) { socket ->
          PairingProtocol.probe(
              DataInputStream(socket.inputStream),
              DataOutputStream(socket.outputStream),
              publicKey,
          )
        }

    fun exchangeDetails(
        ssl: SSLContext,
        publicKey: String,
        deviceName: String?,
    ): PairingProtocol.Response? =
        connect(ssl) { socket ->
          PairingProtocol.exchangeDetails(
              DataInputStream(socket.inputStream),
              DataOutputStream(socket.outputStream),
              publicKey,
              deviceName,
          )
        }

    fun enroll(ssl: SSLContext, pin: String, publicKey: String, deviceName: String?): Enrollment =
        try {
          enrollOnce(ssl, pin, publicKey, PairingProtocol.DeviceDetails(deviceName))
        } catch (_: PairingProtocol.EnrollmentDetailsUnsupported) {
          enrollOnce(ssl, pin, publicKey, details = null)
        }

    private fun enrollOnce(
        ssl: SSLContext,
        pin: String,
        publicKey: String,
        details: PairingProtocol.DeviceDetails?,
    ): Enrollment =
        connect(ssl) { socket ->
          socket.soTimeout = PairingProtocol.ENROLLMENT_TIMEOUT_MS
          val certificate =
              PairingProtocol.certificatePin(socket.session.peerCertificates[0] as X509Certificate)
          val response =
              PairingProtocol.enroll(
                  DataInputStream(socket.inputStream),
                  DataOutputStream(socket.outputStream),
                  certificate,
                  pin,
                  publicKey,
                  details = details,
              )
          Enrollment(
              certificate,
              response.serverKey,
              address,
              checkNotNull(response.companionSlot),
              response.details?.name,
              pairingPort,
          )
        }

    private inline fun <R> connect(ssl: SSLContext, action: (SSLSocket) -> R): R {
      val ip = checkNotNull(address.hostAddress)
      Socket(Proxy.NO_PROXY).use { raw ->
        network.bindSocket(raw)
        raw.connect(
            InetSocketAddress(address, pairingPort),
            PairingProtocol.TIMEOUT_MS,
        )
        raw.soTimeout = PairingProtocol.TIMEOUT_MS
        (ssl.socketFactory.createSocket(raw, ip, pairingPort, true) as SSLSocket)
            .use { socket ->
              socket.enabledProtocols =
                  socket.supportedProtocols
                      .filter { it == "TLSv1.2" || it == "TLSv1.3" }
                      .toTypedArray()
              socket.startHandshake()
              return action(socket)
            }
      }
    }
  }

  @Suppress("DEPRECATION")
  fun snapshot(
      fallback: Inet4Address? = null,
      pairingPort: Int = PairingProtocol.PAIRING_PORT,
  ): List<Host> {
    val wifiNetworks =
        connectivity.allNetworks.filter { network ->
          val capabilities = connectivity.getNetworkCapabilities(network)
          capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true &&
              capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
        }
    return wifiNetworks.flatMap { network ->
      val properties = connectivity.getLinkProperties(network) ?: return@flatMap emptyList()
      val addresses = buildSet {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) properties.dhcpServerAddress?.let(::add)
        properties.routes.filter { it.isDefaultRoute }.mapNotNullTo(this) { it.gateway }
        if (wifiNetworks.size == 1) {
          wifi?.dhcpInfo?.let { dhcp ->
            listOf(dhcp.serverAddress, dhcp.gateway)
                .filter { it != 0 }
                .forEach { ipv4 ->
                  add(
                      InetAddress.getByAddress(
                          ByteArray(4) { index -> (ipv4 ushr (8 * index)).toByte() },
                      ),
                  )
                }
          }
        }
        if (
            fallback != null &&
                properties.linkAddresses.any {
                  isOnSubnet(it.address, it.prefixLength, fallback)
                }
        )
            add(fallback)
      }
      addresses
          .filterIsInstance<Inet4Address>()
          .filterNot { it.isAnyLocalAddress }
          .map { Host(network, it, pairingPort) }
    }
  }

  fun pair(profile: PairingStore.Keys, pin: String, address: String): Enrollment {
    val manual =
        address
            .trim()
            .takeIf { it.isNotEmpty() }
            ?.let {
              parsePairingAddress(it)
                  ?: throw IOException(
                      "Enter the phone’s IPv4 address, optionally followed by a port from 1 to 65535.",
                  )
            }
    val hosts = snapshot(manual?.address, manual?.port ?: PairingProtocol.PAIRING_PORT)
        .filter { manual == null || it.address == manual.address }
    if (hosts.isEmpty())
        throw IOException("Join the phone’s sharing Wi-Fi and check the phone’s IP address")
    val ssl = PairingProtocol.enrollmentTls()
    for (host in hosts) {
      try {
        return host.enroll(ssl, pin, profile.publicKey, deviceName)
      } catch (e: PairingProtocol.Rejected) {
        throw e
      } catch (_: IOException) {
        // DHCP can list both a server and a router. Try the next address.
      }
    }
    throw IOException(
        "Could not reach the phone over Wi-Fi. Try the IP address shown in the phone’s WireGuard settings.",
    )
  }

  companion object {
    data class PairingAddress(val address: Inet4Address, val port: Int)

    fun parsePairingAddress(text: String): PairingAddress? {
      val addressAndPort = text.split(':', limit = 2)
      val address = parseAddress(addressAndPort[0]) ?: return null
      val portText = addressAndPort.getOrNull(1)
      if (portText == null) return PairingAddress(address, PairingProtocol.PAIRING_PORT)
      if (portText.length !in 1..5 || portText.any { it !in '0'..'9' }) return null
      val port = portText.toInt()
      return if (port in 1..65535) PairingAddress(address, port) else null
    }

    fun parseAddress(text: String): Inet4Address? {
      val octets = text.split('.')
      if (octets.size != 4) return null
      val bytes = ByteArray(4)
      for ((index, octet) in octets.withIndex()) {
        if (octet.length !in 1..3 || octet.any { it !in '0'..'9' }) return null
        val value = octet.toIntOrNull() ?: return null
        if (value !in 0..255) return null
        bytes[index] = value.toByte()
      }
      return InetAddress.getByAddress(bytes) as Inet4Address
    }

    fun isOnSubnet(local: InetAddress, prefixLength: Int, peer: Inet4Address): Boolean {
      if (local !is Inet4Address || prefixLength !in 0..32) return false
      val localBytes = local.address
      val peerBytes = peer.address
      return localBytes.indices.all { index ->
        val bits = (prefixLength - index * 8).coerceIn(0, 8)
        val mask = (0xff shl (8 - bits)) and 0xff
        ((localBytes[index].toInt() xor peerBytes[index].toInt()) and mask) == 0
      }
    }

    val request: NetworkRequest =
        NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()
  }
}
