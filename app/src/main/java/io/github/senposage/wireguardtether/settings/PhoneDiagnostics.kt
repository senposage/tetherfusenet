package io.github.senposage.wireguardtether.settings

import android.os.Build
import io.github.senposage.wireguardtether.BuildConfig
import io.github.senposage.wireguardtether.automation.BluetoothAutomationConfig
import io.github.senposage.wireguardtether.automation.BluetoothAutomationController
import io.github.senposage.wireguardtether.automation.BluetoothAutomationPreferences
import io.github.senposage.wireguardtether.server.status.RunningStatus
import io.github.senposage.wireguardtether.service.prereq.HotspotRequirements
import io.github.senposage.wireguardtether.service.prereq.HotspotStartBlocker
import io.github.senposage.wireguardtether.service.tile.TileHandler
import io.github.senposage.wireguardtether.wireguard.ReleaseDiagnostics
import io.github.senposage.wireguardtether.wireguard.WireGuardGateway
import io.github.senposage.wireguardtether.wireguard.WireGuardNative
import javax.inject.Inject
import kotlinx.coroutines.flow.first

internal class PhoneDiagnostics
@Inject
constructor(
    private val bluetooth: BluetoothAutomationPreferences,
    private val controller: BluetoothAutomationController,
    private val gateway: WireGuardGateway,
    private val tileHandler: TileHandler,
    private val requirements: HotspotRequirements,
) {
  suspend fun snapshot(): ReleaseDiagnostics.Phone {
    val config =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) bluetooth.config.first() else null
    val sharing = tileHandler.getOverallStatus()
    gateway.load()
    return phoneDiagnostics(
        version = BuildConfig.VERSION_NAME,
        sdk = Build.VERSION.SDK_INT,
        config = config,
        sharing = sharing,
        wireGuardEnabled = gateway.enabled.first(),
        event = controller.lastBluetoothEvent.value,
        lastPacketMillis =
            if (gateway.status.value is WireGuardGateway.Status.Listening) {
              WireGuardNative.latestPacketTime()
            } else {
              null
            },
        blockers = if (sharing == RunningStatus.NotRunning) requirements.blockers() else emptyList(),
    )
  }
}

internal fun phoneDiagnostics(
    version: String,
    sdk: Int,
    config: BluetoothAutomationConfig?,
    sharing: RunningStatus,
    wireGuardEnabled: Boolean,
    event: BluetoothAutomationController.ObservedBluetoothEvent?,
    lastPacketMillis: Long?,
    blockers: Collection<HotspotStartBlocker>,
): ReleaseDiagnostics.Phone =
    ReleaseDiagnostics.Phone(
        version = version,
        sdk = sdk,
        sharing =
            when (sharing) {
              RunningStatus.NotRunning -> ReleaseDiagnostics.Sharing.STOPPED
              RunningStatus.Starting -> ReleaseDiagnostics.Sharing.STARTING
              RunningStatus.Running -> ReleaseDiagnostics.Sharing.ACTIVE
              RunningStatus.Stopping -> ReleaseDiagnostics.Sharing.STOPPING
              is RunningStatus.Error -> ReleaseDiagnostics.Sharing.ERROR
            },
        wireGuardEnabled = wireGuardEnabled,
        bluetoothMode =
            when {
              config == null -> ReleaseDiagnostics.BluetoothMode.UNAVAILABLE
              config.associationIds.isEmpty() -> ReleaseDiagnostics.BluetoothMode.OFF
              config.usesPolling -> ReleaseDiagnostics.BluetoothMode.POLLING
              else -> ReleaseDiagnostics.BluetoothMode.SYSTEM_EVENTS
            },
        pollingSeconds = config?.pollIntervalSeconds,
        lastBluetoothEvent = event?.event,
        lastBluetoothEventMillis = event?.timestampMillis,
        lastWireGuardPacketMillis = lastPacketMillis,
        startBlockers = blockers.mapTo(mutableSetOf()) { ReleaseDiagnostics.StartBlocker.valueOf(it.name) },
    )
