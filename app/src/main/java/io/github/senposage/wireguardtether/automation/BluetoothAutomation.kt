/*
 * Copyright 2026 pyamsoft
 * Modified for Wire Guard Tether.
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

package io.github.senposage.wireguardtether.automation

import android.Manifest
import android.companion.AssociationInfo
import android.companion.CompanionDeviceManager
import android.companion.ObservingDevicePresenceRequest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import com.pyamsoft.pydroid.util.AppDispatchers
import io.github.senposage.wireguardtether.core.Timber
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

@Singleton
internal class BluetoothAutomation
@Inject
constructor(
    private val context: Context,
    private val preferences: BluetoothAutomationPreferences,
    private val controller: BluetoothAutomationController,
    private val dispatchers: AppDispatchers,
    private val reader: BluetoothConnectionReader,
) {
  private val edits = Mutex()
  val config = preferences.config

  // Finish confirmed changes even if the Settings screen closes during the write.
  private suspend fun <T> edit(block: suspend () -> T): T =
      withContext(dispatchers.main + NonCancellable) { edits.withLock { block() } }

  @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
  suspend fun setPollIntervalSeconds(seconds: Int) = edit {
    val systemEventsOnly = seconds == BluetoothAutomationConfig.SYSTEM_EVENTS_ONLY
    applyMonitoring(config.first().copy(systemEventsOnly = systemEventsOnly)) {
      preferences.setPollIntervalSeconds(seconds)
    }
  }

  @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
  suspend fun restoreAfterStartup() = edit {
    val current = config.first()
    applyMonitoring(current, save = {})
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA && !current.usesPolling) {
      val manager = context.getSystemService(CompanionDeviceManager::class.java)
      if (manager != null) reconcileLegacyLinks(selected(manager, current.associationIds))
    }
  }

  @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
  private suspend fun applyMonitoring(
      config: BluetoothAutomationConfig,
      save: suspend () -> Unit,
  ) {
    applyBluetoothMonitoringMode(
        config = config,
        save = save,
        restoreEvents = { ids ->
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
            val manager = checkNotNull(context.getSystemService(CompanionDeviceManager::class.java))
            for (association in selected(manager, ids)) {
              manager.startObservingDevicePresence(observation(association.id))
            }
          }
        },
        startPolling = { BluetoothPollingService.start(context) },
        stopPolling = { BluetoothPollingService.stop(context) },
    )
  }

  @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
  suspend fun add(manager: CompanionDeviceManager, association: AssociationInfo, replaceId: Int?) =
      edit {
        val id = association.id
        val previous = config.first()
        val oldIds = previous.associationIds
        val newIds = if (replaceId == null) oldIds + id else oldIds - replaceId + id
        try {
          // The companion service can report an existing connection as soon as observation starts.
          preferences.setAssociationIds(newIds)
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
            manager.startObservingDevicePresence(observation(id))
          } else if (!previous.usesPolling) {
            reconcileLegacyLinks(listOf(association))
          }
          if (previous.usesPolling) BluetoothPollingService.start(context)
        } catch (error: Exception) {
          runCatching { preferences.setAssociationIds(oldIds) }.onFailure(error::addSuppressed)
          if (id !in oldIds) {
            runCatching { disassociate(manager, id) }.onFailure(error::addSuppressed)
            controller.onRemoved(id, immediately = oldIds.isEmpty())
          }
          throw error
        }
        if (replaceId != null && replaceId != id) {
          try {
            disassociate(manager, replaceId)
          } catch (error: RuntimeException) {
            Timber.e(error) { "Could not release the previous Bluetooth association" }
          }
          controller.onRemoved(replaceId)
        }
      }

  @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
  suspend fun selected(manager: CompanionDeviceManager, ids: Set<Int>): List<AssociationInfo> =
      withContext(dispatchers.io) { manager.myAssociations.filter { it.id in ids } }

  suspend fun restoreObservations(manager: CompanionDeviceManager, ids: Set<Int>) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA) return
    for (association in selected(manager, ids)) {
      try {
        manager.startObservingDevicePresence(observation(association.id))
      } catch (error: RuntimeException) {
        Timber.e(error) { "Could not restore a Bluetooth association" }
      }
    }
  }

  @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
  suspend fun remove(manager: CompanionDeviceManager, id: Int) = edit {
    val previous = config.first().associationIds
    val remaining = previous - id
    preferences.setAssociationIds(remaining)
    try {
      disassociate(manager, id)
    } catch (error: RuntimeException) {
      runCatching { preferences.setAssociationIds(previous) }.onFailure(error::addSuppressed)
      throw error
    }
    controller.onRemoved(id, immediately = remaining.isEmpty())
    if (remaining.isEmpty()) BluetoothPollingService.stop(context)
  }

  @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
  private fun disassociate(manager: CompanionDeviceManager, id: Int) {
    if (manager.myAssociations.any { it.id == id }) {
      // Disassociation also unregisters observation. Android retains the Bluetooth pairing.
      manager.disassociate(id)
    }
  }

  @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
  private suspend fun reconcileLegacyLinks(associations: List<AssociationInfo>) {
    val devices = associations.mapNotNull { association ->
      association.deviceMacAddress?.let { association.id to it }
    }.toMap()
    if (devices.isEmpty()) return
    if (
        ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) !=
            PackageManager.PERMISSION_GRANTED
    ) {
      return
    }
    val revisions = controller.snapshotRevisions(devices.keys)
    val snapshot = reader.readConnections(devices.values)
    controller.applySnapshot(
        revisions,
        devices.mapValues { (_, address) -> snapshot[address] },
        legacyAudioSnapshot = true,
    )
  }

  @RequiresApi(Build.VERSION_CODES.BAKLAVA)
  private fun observation(id: Int): ObservingDevicePresenceRequest =
      ObservingDevicePresenceRequest.Builder().setAssociationId(id).build()
}
