package io.github.senposage.wireguardtether.wireguard

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.Uri
import android.util.AtomicFile
import com.pyamsoft.pydroid.util.AppDispatchers
import io.github.senposage.wireguardtether.core.Timber
import io.github.senposage.wireguardtether.server.broadcast.BroadcastNetworkStatus
import io.github.senposage.wireguardtether.server.broadcast.BroadcastNetworkStatus.ConnectionInfo
import io.github.senposage.wireguardtether.server.broadcast.BroadcastNetworkStatus.GroupInfo
import io.github.senposage.wireguardtether.server.clients.WireGuardClientActivity
import io.github.senposage.wireguardtether.server.network.SocketBinder
import io.github.senposage.wireguardtether.server.status.RunningStatus
import io.github.senposage.wireguardtether.server.status.WireGuardServiceStatus
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private const val DEFAULT_WIFI_DIRECT_ADDRESS = "192.168.49.1"

internal fun isWireGuardAddress(address: String): Boolean {
  val octets = address.split('.')
  return octets.size == 4 &&
      octets.all { octet ->
        val value = octet.toIntOrNull() ?: return@all false
        value in 0..255 && value.toString() == octet
      }
}

@Singleton
internal class WireGuardGateway
@Inject
internal constructor(
    private val context: Context,
    private val broadcastStatus: BroadcastNetworkStatus,
    private val socketBinder: SocketBinder,
    private val clientActivity: WireGuardClientActivity,
    private val serviceStatus: WireGuardServiceStatus,
    private val networkPreferences: WireGuardNetworkPreferences,
    private val pairing: WireGuardPairingServer,
    private val dispatchers: AppDispatchers,
) {
  private val profileFile by lazy {
    AtomicFile(File(context.noBackupFilesDir, "wireguard-profile"))
  }
  private val mutableExportHost = MutableStateFlow(DEFAULT_WIFI_DIRECT_ADDRESS)
  val exportHost = mutableExportHost.asStateFlow()
  private val connectivity by lazy { context.getSystemService(ConnectivityManager::class.java) }
  private val profileLock = Mutex()
  private var loaded = false
  private val profile = MutableStateFlow<Profile?>(null)
  val enabled = profile.map { it?.enabled == true }.distinctUntilChanged()
  private val companionDetails = MutableStateFlow<Map<Int, PairedCompanion>>(emptyMap())
  val pairedCompanions =
      combine(profile, companionDetails) { config, details ->
            config?.companions?.peers.orEmpty()
                .sortedBy(CompanionPeer::number)
                .map { details[it.slot] ?: PairedCompanion(it.slot, it.number) }
          }
          .distinctUntilChanged()
  val pairingCode = pairing.code
  private val mutablePairingError = MutableStateFlow<String?>(null)
  val pairingError = mutablePairingError.asStateFlow()

  private val mutableStatus = MutableStateFlow<Status>(Status.Waiting)
  val status = mutableStatus.asStateFlow()

  private fun updateStatus(current: Status = mutableStatus.value) {
    mutableStatus.value = current
    serviceStatus.update(
        enabled = profile.value?.enabled == true,
        status =
            when {
              current is Status.Error -> RunningStatus.ProxyError(IOException(current.reason))
              profile.value?.enabled != true -> RunningStatus.NotRunning
              current is Status.Listening -> RunningStatus.Running
              else -> RunningStatus.Starting
            },
    )
  }

  sealed interface Status {
    data object Waiting : Status

    data class Listening(val host: String) : Status

    data class Error(val reason: String) : Status
  }

  data class PairedCompanion(
      val slot: Int,
      val number: Int,
      val address: String? = null,
      val name: String? = null,
  )

  private data class Profile(
      val enabled: Boolean,
      val host: Keys,
      val client: Keys,
      val companions: CompanionPeers,
  )

  private class Keys(val privateKey: String, val publicKey: String) {
    companion object {
      fun generate(): Keys {
        val keys =
            WireGuardNative.generateKeyPair()?.split('\n')
                ?: throw IOException("Could not generate WireGuard keys")
        return Keys(keys[0], keys[1])
      }
    }
  }

  private suspend fun loadProfile() {
    if (loaded) return
    try {
      val fields = profileFile.readFully().decodeToString().split('\n')
      if (fields.size < 5) throw IOException("Could not read the WireGuard profile")
      val enabled =
          fields[0].toBooleanStrictOrNull()
              ?: throw IOException("Could not read the WireGuard profile")
      profile.value =
          Profile(
              enabled,
              Keys(fields[1], fields[2]),
              Keys(fields[3], fields[4]),
              CompanionPeers.decode(fields.drop(5)),
          )
    } catch (_: FileNotFoundException) {
      // A profile is created the first time WireGuard is enabled.
    }
    val peers = profile.value?.companions?.peers.orEmpty()
    val network =
        try {
          networkPreferences.read(peers.map(CompanionPeer::slot))
        } catch (error: IOException) {
          Timber.e(error) { "Could not load WireGuard network preferences" }
          null
        }
    companionDetails.value =
        peers.associate { peer ->
          val slot = peer.slot
          slot to
              PairedCompanion(
                  slot,
                  peer.number,
                  network?.peers?.get(slot)?.address,
                  network?.peers?.get(slot)?.name,
              )
        }
    mutableExportHost.value =
        network?.exportHost?.takeIf(::isWireGuardAddress)
            ?: DEFAULT_WIFI_DIRECT_ADDRESS
    loaded = true
    updateStatus()
  }

  suspend fun load() = withContext(dispatchers.io) { profileLock.withLock { loadProfile() } }

  suspend fun setEnabled(enabled: Boolean) =
      withContext(dispatchers.io) {
        profileLock.withLock {
          loadProfile()
          val existing = profile.value
          if ((existing?.enabled == true) == enabled) return@withLock
          val updated =
              Profile(
                  enabled,
                  existing?.host ?: Keys.generate(),
                  existing?.client ?: Keys.generate(),
                  existing?.companions ?: CompanionPeers.EMPTY,
              )
          saveProfile(updated)
        }
      }

  private fun saveProfile(updated: Profile) {
    val data =
        (listOf(
                updated.enabled.toString(),
                updated.host.privateKey,
                updated.host.publicKey,
                updated.client.privateKey,
                updated.client.publicKey,
            ) + updated.companions.encode())
            .joinToString("\n")
    val output = profileFile.startWrite()
    try {
      output.write(data.encodeToByteArray())
      profileFile.finishWrite(output)
    } catch (e: IOException) {
      profileFile.failWrite(output)
      throw e
    }
    profile.value = updated
    updateStatus()
  }

  suspend fun issuePairingCode() =
      withContext(dispatchers.io) {
        profileLock.withLock {
          if (status.value !is Status.Listening || mutablePairingError.value != null) {
            throw IOException("Start sharing before pairing")
          }
          pairing.issueCode()
        }
      }

  private fun updateNativePeer(peer: CompanionPeer, adding: Boolean) {
    val error =
        if (adding) {
          WireGuardNative.addCompanionPeer(
              peer.publicKey,
              CompanionAddress.ipv4(peer.slot),
              CompanionAddress.ipv6(peer.slot),
          )
        } else {
          WireGuardNative.removeCompanionPeer(peer.publicKey)
        }
    if (error != null) throw IOException(error)
  }

  suspend fun removeCompanion(slot: Int) =
      withContext(dispatchers.io) {
        profileLock.withLock {
          loadProfile()
          val config = profile.value ?: return@withLock
          val peer = config.companions.peers.firstOrNull { it.slot == slot } ?: return@withLock
          updateCompanions(
              config.copy(companions = config.companions.remove(peer)), peer, adding = false,
          )
          companionDetails.value -= slot
          saveNetworkPreferences { networkPreferences.setPeer(slot, null) }
        }
      }

  private fun updateCompanions(updated: Profile, peer: CompanionPeer, adding: Boolean) {
    val listening = status.value is Status.Listening
    if (listening) updateNativePeer(peer, adding)
    try {
      saveProfile(updated)
    } catch (e: IOException) {
      if (listening) {
        try {
          updateNativePeer(peer, !adding)
        } catch (rollback: IOException) {
          e.addSuppressed(rollback)
        }
      }
      throw e
    }
  }

  private suspend fun pairingResponse(
      request: PairingProtocol.Request,
      address: String?,
  ): PairingProtocol.Response? =
      profileLock.withLock {
        val config = profile.value?.takeIf { it.enabled } ?: return@withLock null
        if (status.value !is Status.Listening) return@withLock null
        val existing = config.companions.peers.firstOrNull { it.publicKey == request.publicKey }
        when (request) {
          is PairingProtocol.Request.Probe ->
              existing?.let { PairingProtocol.Response(config.host.publicKey) }
          is PairingProtocol.Request.Details -> {
            // Only exchange names after WireGuard has observed this peer on the same Wi-Fi IP.
            if (
                existing == null ||
                    address == null ||
                    livePeerAddresses()[existing.publicKey] != address
            ) {
              return@withLock null
            }
            rememberCompanion(existing, address, request.deviceName)
            PairingProtocol.Response(
                config.host.publicKey,
                details = PairingProtocol.DeviceDetails(LocalDeviceName.read(context)),
            )
          }
          is PairingProtocol.Request.Enroll -> {
            if (
                !pairing.isCurrent(request.pin) ||
                    request.publicKey == config.host.publicKey ||
                    request.publicKey == config.client.publicKey
            ) {
              return@withLock null
            }
            val slot = existing?.slot ?: config.companions.nextSlot
            if (
                !CompanionAddress.isValid(slot) ||
                    (!request.supportsAssignedAddress && slot != CompanionAddress.FIRST_SLOT)
            ) {
              return@withLock null
            }
            val peer =
                existing ?: run {
                  val updated = config.companions.add(request.publicKey)
                  val newPeer = updated.peers.last()
                  updateCompanions(config.copy(companions = updated), newPeer, adding = true)
                  newPeer
                }
            rememberCompanion(peer, address, request.details?.name)
            pairing.clearCode()
            PairingProtocol.Response(
                config.host.publicKey,
                slot.takeIf { request.supportsAssignedAddress },
                request.details?.let { PairingProtocol.DeviceDetails(LocalDeviceName.read(context)) },
            )
          }
        }
      }

  private suspend fun rememberCompanion(peer: CompanionPeer, address: String?, name: String?) {
    val slot = peer.slot
    val previous = companionDetails.value[slot]
    val lastAddress = address ?: previous?.address
    val displayName = name?.trim()?.takeIf { it.isNotEmpty() && it != lastAddress } ?: previous?.name
    val updated = PairedCompanion(slot, peer.number, lastAddress, displayName)
    if (previous == updated) return
    companionDetails.value += slot to updated
    saveNetworkPreferences {
      networkPreferences.setPeer(slot, WireGuardNetworkPreferences.Peer(lastAddress, displayName))
    }
  }

  private suspend fun saveNetworkPreferences(update: suspend () -> Unit) {
    try {
      update()
    } catch (error: IOException) {
      Timber.e(error) { "Could not save WireGuard network preferences" }
    }
  }

  suspend fun watchCompanionDetails() = withContext(dispatchers.io) {
    combine(status, broadcastStatus.onGroupInfoChanged()) { current, group -> current to group }
        .collectLatest { (current, group) ->
          if (current !is Status.Listening) return@collectLatest
          val names =
              (group as? GroupInfo.Connected)?.clients.orEmpty().associate { it.ipAddress to it.name }
          while (true) {
            profileLock.withLock {
              val peers = profile.value?.companions?.peers.orEmpty()
              if (peers.isNotEmpty()) {
                val addresses = livePeerAddresses()
                for (peer in peers) {
                  val address = addresses[peer.publicKey] ?: continue
                  val name = companionDetails.value[peer.slot]?.name ?: names[address]
                  rememberCompanion(peer, address, name)
                }
              }
            }
            delay(3_000L)
          }
        }
  }

  private fun livePeerAddresses(): Map<String, String> =
      WireGuardNative.peerAddresses()
          .lineSequence()
          .filter { '\t' in it }
          .associate { it.substringBefore('\t') to it.substringAfter('\t') }

  suspend fun export(uri: Uri, host: String) =
      withContext(dispatchers.io) {
        profileLock.withLock {
          loadProfile()
          val config =
              profile.value?.takeIf { it.enabled } ?: throw IOException("Enable WireGuard first")
          val address = host.trim()
          if (!isWireGuardAddress(address)) throw IOException("Enter a valid IPv4 address")
          val text =
              """
        [Interface]
        PrivateKey = ${config.client.privateKey}
        Address = $CLIENT_IPV4/32, $CLIENT_IPV6/128
        DNS = 1.1.1.1, 2606:4700:4700::1111
        MTU = 1280

        [Peer]
        PublicKey = ${config.host.publicKey}
        AllowedIPs = 0.0.0.0/0, ::/0
        Endpoint = $address:${WireGuardNative.TUNNEL_PORT}
        PersistentKeepalive = 25
      """
                  .trimIndent() + "\n"
          val output =
              context.contentResolver.openOutputStream(uri, "wt")
                  ?: throw IOException("Could not create the WireGuard configuration file")
          output.use { it.write(text.encodeToByteArray()) }
        }
      }

  private fun defaultNetworkChanges() = callbackFlow {
    val manager = checkNotNull(connectivity)
    val callback =
        object : ConnectivityManager.NetworkCallback() {
          override fun onAvailable(network: Network) {
            trySend(network.networkHandle)
          }

          override fun onLost(network: Network) {
            trySend(manager.activeNetwork?.networkHandle ?: 0L)
          }
        }
    trySend(manager.activeNetwork?.networkHandle ?: 0L)
    manager.registerDefaultNetworkCallback(callback)
    awaitClose { manager.unregisterNetworkCallback(callback) }
  }

  private suspend fun listen(host: String, config: Profile) {
    var started = false
    try {
      socketBinder.withMobileDataNetworkActive { binder ->
        val preferredNetwork = binder.preferredNetwork()
        val preferred = preferredNetwork.value?.networkHandle ?: 0L
        val current =
            preferred.takeIf { it != 0L } ?: connectivity?.activeNetwork?.networkHandle ?: 0L
        val error =
            WireGuardNative.start(
                host,
                config.host.privateKey,
                config.client.publicKey,
                CLIENT_IPV4,
                CLIENT_IPV6,
                WireGuardNative.TUNNEL_PORT,
                preferred,
                current,
            )
        if (error != null) throw IOException(error)
        started = true
        clientActivity.monitor(WireGuardNative::latestPacketTime)
        profileLock.withLock {
          profile.value?.companions?.peers.orEmpty().forEach { updateNativePeer(it, adding = true) }
          if (mutableExportHost.value != host) {
            saveNetworkPreferences { networkPreferences.setExportHost(host) }
            mutableExportHost.value = host
          }
          updateStatus(Status.Listening(host))
        }
        mutablePairingError.value = null
        coroutineScope {
          launch {
            try {
              pairing.serve(host, ::pairingResponse)
            } catch (e: CancellationException) {
              throw e
            } catch (_: Exception) {
              mutablePairingError.value = "Could not start Wi-Fi pairing"
              pairing.clearCode()
            }
          }
          combine(preferredNetwork, defaultNetworkChanges()) { network, default ->
                val handle = network?.networkHandle ?: 0L
                handle to (if (handle == 0L) default else handle)
              }
              .distinctUntilChanged()
              .collect { (network, route) ->
                WireGuardNative.updateNetwork(network, route)
              }
        }
      }
    } finally {
      if (started) {
        withContext(NonCancellable) {
          profileLock.withLock {
            updateStatus(Status.Waiting)
            pairing.clearCode()
            clientActivity.stop()
            WireGuardNative.stop()
          }
        }
      }
    }
  }

  suspend fun run(): Unit =
      withContext(dispatchers.io) {
        try {
          load()
          combine(profile, broadcastStatus.onConnectionInfoChanged()) { config, connection ->
                config
                    ?.takeIf { it.enabled }
                    ?.let {
                      (connection as? ConnectionInfo.Connected)?.hostName?.let { host ->
                        host to config
                      }
                    }
              }
              .distinctUntilChanged { old, new ->
                old?.first == new?.first &&
                    old?.second?.host === new?.second?.host &&
                    old?.second?.client === new?.second?.client
              }
              .collectLatest { request ->
                updateStatus(Status.Waiting)
                if (request == null) return@collectLatest
                try {
                  serviceStatus.withTransport { listen(request.first, request.second) }
                } catch (e: CancellationException) {
                  throw e
                } catch (e: Exception) {
                  updateStatus(Status.Error(e.message ?: "Could not start WireGuard"))
                }
              }
        } catch (e: IOException) {
          updateStatus(Status.Error(e.message ?: "Could not load the WireGuard profile"))
        }
      }

  companion object {
    private const val CLIENT_IPV4 = "10.215.67.2"
    private const val CLIENT_IPV6 = "fd84:36ea:6f51::2"
  }
}
