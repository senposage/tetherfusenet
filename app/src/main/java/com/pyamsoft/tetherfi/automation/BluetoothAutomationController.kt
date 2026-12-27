/*
 * Copyright 2026 pyamsoft
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at:
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.pyamsoft.tetherfi.automation

import android.content.Context
import com.pyamsoft.pydroid.util.AppDispatchers
import com.pyamsoft.tetherfi.R
import com.pyamsoft.tetherfi.core.AppCoroutineScope
import com.pyamsoft.tetherfi.core.Timber
import com.pyamsoft.tetherfi.core.notification.NotificationErrorLauncher
import com.pyamsoft.tetherfi.server.status.RunningStatus
import com.pyamsoft.tetherfi.service.ServiceLauncher
import com.pyamsoft.tetherfi.service.prereq.HotspotRequirements
import com.pyamsoft.tetherfi.service.prereq.HotspotStartBlocker
import com.pyamsoft.tetherfi.service.tile.TileHandler
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

@Singleton
internal class BluetoothAutomationController
@Inject
constructor(
    private val context: Context,
    private val preferences: BluetoothAutomationPreferences,
    private val presence: BluetoothPresence,
    private val serviceLauncher: ServiceLauncher,
    private val requirements: HotspotRequirements,
    private val tileHandler: TileHandler,
    private val errorLauncher: NotificationErrorLauncher,
    private val appScope: AppCoroutineScope,
    private val dispatchers: AppDispatchers,
) {

  private val events = Mutex()
  private var pendingStart: Job? = null
  private var pendingStop: Job? = null

  private suspend fun <T> processEvent(block: suspend () -> T): T =
      withContext(dispatchers.main) { events.withLock { block() } }

  fun reportConnection(associationId: Int, connected: Boolean) {
    appScope.launch(context = dispatchers.main) {
      try {
        updateConnection(associationId, connected)
      } catch (error: IOException) {
        Timber.e(error) { "Could not load Bluetooth automation settings" }
        onMonitoringUnavailable()
      }
    }
  }

  suspend fun updateConnection(associationId: Int, connected: Boolean) = processEvent {
    if (associationId in preferences.config.first().associationIds) {
      if (connected) recordConnected(associationId) else recordDisconnected(associationId)
    }
  }

  suspend fun snapshotRevisions(ids: Set<Int>): Map<Int, Long> = processEvent {
    ids.associateWith(presence::revision)
  }

  suspend fun applySnapshot(
      revisions: Map<Int, Long>,
      connections: Map<Int, Boolean?>,
  ) = processEvent {
    val selected = preferences.config.first().associationIds
    for ((id, connected) in connections) {
      if (id !in selected || revisions[id] != presence.revision(id)) continue
      when (connected) {
        true -> recordConnected(id)
        false -> recordDisconnected(id)
        null -> Unit
      }
    }
  }

  private fun recordConnected(associationId: Int) {
    if (
        pendingStart?.isActive != true &&
            pendingStop?.isActive != true &&
            !serviceLauncher.isBluetoothOwned()
    ) {
      // A manual stop or a failed start leaves already-connected devices ineligible until they
      // reconnect, but a new connection can claim the next session.
      presence.releaseActiveDevice()
    }
    if (!presence.recordConnected(associationId)) return
    pendingStop?.cancel()
    pendingStart = appScope.launch(context = dispatchers.main) { startProxy(associationId) }
  }

  suspend fun onRemoved(associationId: Int, immediately: Boolean = false) = processEvent {
    if (immediately) clearMonitoring() else recordDisconnected(associationId)
  }

  private fun recordDisconnected(associationId: Int) {
    if (!presence.recordDisconnected(associationId)) return
    pendingStart?.cancel()
    pendingStop?.cancel()
    pendingStop =
        appScope.launch(context = dispatchers.main) {
          delay(DISCONNECT_GRACE_MS)
          processEvent {
            if (!presence.finishDisconnect(associationId)) return@processEvent
            serviceLauncher.stopForegroundFromBluetooth()
            val selected =
                try {
                  preferences.config.first().associationIds
                } catch (error: IOException) {
                  Timber.e(error) { "Could not load Bluetooth settings for handoff" }
                  return@processEvent
                }
            val nextId = presence.claimStandby(selected)
            if (nextId != null) {
              pendingStart = appScope.launch(context = dispatchers.main) { startProxy(nextId) }
            }
          }
        }
  }

  suspend fun onMonitoringUnavailable() = processEvent { clearMonitoring() }

  private fun clearMonitoring() {
    presence.clear()
    pendingStart?.cancel()
    pendingStop?.cancel()
    serviceLauncher.stopForegroundFromBluetooth()
  }

  private suspend fun startProxy(associationId: Int) {
    val ready =
        withTimeoutOrNull(HANDOFF_TIMEOUT_MS) {
          serviceLauncher.awaitBluetoothShutdown()
          true
        }
    if (ready != true) {
      Timber.w { "Previous proxy session did not finish shutting down" }
      showStartError()
      return
    }
    if (!presence.isActiveAndConnected(associationId)) return
    if (tileHandler.getOverallStatus() != RunningStatus.NotRunning) return
    var blockers = requirements.blockers()
    // Wi-Fi can still be initializing when the phone reconnects immediately after boot.
    var wifiChecks = 0
    while (blockers.singleOrNull() == HotspotStartBlocker.WIFI && wifiChecks < 3) {
      delay(1_000L)
      blockers = requirements.blockers()
      wifiChecks++
    }
    val failed =
        processEvent {
          val selected =
              try {
                preferences.config.first().associationIds
              } catch (error: IOException) {
                Timber.e(error) { "Could not load Bluetooth settings before starting sharing" }
                return@processEvent false
              }
          if (
              associationId !in selected ||
                  !presence.isActiveAndConnected(associationId) ||
                  tileHandler.getOverallStatus() != RunningStatus.NotRunning
          ) {
            return@processEvent false
          }
          if (blockers.isNotEmpty()) {
            Timber.w { "Bluetooth automation could not start the proxy: $blockers" }
            return@processEvent true
          }
          try {
            serviceLauncher.startForegroundFromBluetooth()
            false
          } catch (error: IllegalStateException) {
            Timber.e(error) { "Bluetooth automation could not start the proxy" }
            true
          } catch (error: SecurityException) {
            Timber.e(error) { "Bluetooth automation lacks permission to start the proxy" }
            true
          }
        }
    if (failed) showStartError()
  }

  private suspend fun showStartError() {
    errorLauncher.showError(
        IllegalStateException(context.getString(R.string.bluetooth_automation_blocked)),
    )
  }

  private companion object {
    private const val DISCONNECT_GRACE_MS = 2_000L
    private const val HANDOFF_TIMEOUT_MS = 15_000L
  }
}
