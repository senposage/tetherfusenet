package io.github.senposage.wireguardtether.wireguard

import java.time.Instant

/** Diagnostic output is limited to state, software versions, and timestamps. */
object ReleaseDiagnostics {
  enum class Sharing { STOPPED, STARTING, ACTIVE, STOPPING, ERROR }
  enum class BluetoothMode { UNAVAILABLE, OFF, SYSTEM_EVENTS, POLLING }
  enum class BluetoothEvent { CONNECTED, DISCONNECTED }
  enum class StartBlocker { PERMISSION, VPN, LOCATION, BACKGROUND_DATA, WIFI }

  enum class Tunnel {
    STOPPED,
    PAIRING_REQUIRED,
    VPN_APPROVAL_REQUIRED,
    WAITING_FOR_WIFI,
    WAITING_FOR_HANDSHAKE,
    CONNECTED,
    RETRYING,
    ACCESS_REVOKED,
  }

  data class Phone(
      val version: String,
      val sdk: Int,
      val sharing: Sharing,
      val wireGuardEnabled: Boolean,
      val bluetoothMode: BluetoothMode,
      val pollingSeconds: Int? = null,
      val lastBluetoothEvent: BluetoothEvent? = null,
      val lastBluetoothEventMillis: Long? = null,
      val lastWireGuardPacketMillis: Long? = null,
      val startBlockers: Set<StartBlocker> = emptySet(),
  ) {
    fun render(): String =
        buildString {
          appendLine("Wire Guard Tether diagnostics (phone)")
          appendLine("App: $version")
          appendLine("Android API: $sdk")
          appendLine("Sharing: ${sharing.name}")
          appendLine("WireGuard enabled: $wireGuardEnabled")
          append("Bluetooth monitoring: ${bluetoothMode.name}")
          if (bluetoothMode == BluetoothMode.POLLING && pollingSeconds != null) {
            append(" ($pollingSeconds s)")
          }
          appendLine()
          appendLine("Last Bluetooth event: ${lastBluetoothEvent?.name ?: "none"}")
          appendLine("Last Bluetooth event time: ${formatTime(lastBluetoothEventMillis)}")
          appendLine("Last authenticated WireGuard packet: ${formatTime(lastWireGuardPacketMillis)}")
          if (startBlockers.isNotEmpty() && sharing == Sharing.STOPPED) {
            val blockers = startBlockers.sortedBy(StartBlocker::ordinal).joinToString { it.name }
            appendLine("Sharing blocked by: $blockers")
          }
        }.trimEnd()
  }

  data class Companion(
      val version: String,
      val sdk: Int,
      val paired: Boolean?,
      val alwaysOn: Boolean?,
      val tunnel: Tunnel,
      val lastHandshakeSeconds: Long? = null,
  ) {
    fun render(): String =
        buildString {
          appendLine("Wire Guard Tether diagnostics (companion)")
          appendLine("App: $version")
          appendLine("Android API: $sdk")
          appendLine("Paired: ${paired ?: "unknown"}")
          appendLine("Tunnel: ${tunnel.name}")
          appendLine("Always-on VPN: ${alwaysOn ?: "unknown"}")
          val handshake = lastHandshakeSeconds?.takeIf { it > 0L }?.let(Instant::ofEpochSecond)
          appendLine("Last WireGuard handshake: ${handshake ?: "none"}")
        }.trimEnd()
  }

  private fun formatTime(epochMillis: Long?): String =
      epochMillis?.takeIf { it > 0L }?.let(Instant::ofEpochMilli)?.toString() ?: "none"
}
