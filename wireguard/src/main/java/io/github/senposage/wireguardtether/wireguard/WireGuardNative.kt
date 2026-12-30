package io.github.senposage.wireguardtether.wireguard

object WireGuardNative {
  const val TUNNEL_PORT = 51820

  init {
    System.loadLibrary("wireguardtether_native")
  }

  external fun generateKeyPair(): String?

  external fun start(
      host: String,
      privateKey: String,
      peerKey: String,
      clientIPv4: String,
      clientIPv6: String,
      port: Int,
      preferred: Long,
      current: Long,
  ): String?

  external fun updateNetwork(preferred: Long, current: Long)

  external fun latestPacketTime(): Long
  external fun peerAddresses(): String

  external fun stop()

  external fun addCompanionPeer(publicKey: String, ipv4: String, ipv6: String): String?
  external fun removeCompanionPeer(publicKey: String): String?

  external fun startClient(
      tun: Int,
      socket: Int,
      privateKey: String,
      serverKey: String,
      endpoint: String,
  ): String?

  external fun clientHandshakeTime(): Long

  external fun stopClient()
}
