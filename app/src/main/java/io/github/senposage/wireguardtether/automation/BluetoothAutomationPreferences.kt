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

import android.content.Context
import androidx.datastore.core.DataMigration
import androidx.datastore.core.DataStore
import androidx.datastore.migrations.SharedPreferencesMigration
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

internal data class BluetoothAutomationConfig(
    val associationIds: Set<Int> = emptySet(),
    val pollIntervalSeconds: Int = DEFAULT_POLL_SECONDS,
    val systemEventsOnly: Boolean = true,
) {
  val usesPolling: Boolean
    get() = !systemEventsOnly

  fun canPoll(hasBluetoothPermission: Boolean): Boolean =
      usesPolling && associationIds.isNotEmpty() && hasBluetoothPermission

  val monitoringOption: Int
    get() = if (usesPolling) pollIntervalSeconds else SYSTEM_EVENTS_ONLY

  companion object {
    const val SYSTEM_EVENTS_ONLY = 0
    const val DEFAULT_POLL_SECONDS = 10
    val POLL_INTERVALS = listOf(5, DEFAULT_POLL_SECONDS, 15, 30, 60)
    val MONITORING_OPTIONS = listOf(SYSTEM_EVENTS_ONLY) + POLL_INTERVALS
  }
}

internal suspend fun applyBluetoothMonitoringMode(
    config: BluetoothAutomationConfig,
    save: suspend () -> Unit,
    restoreEvents: suspend (Set<Int>) -> Unit,
    startPolling: () -> Unit,
    stopPolling: () -> Unit,
) {
  val ids = config.associationIds
  if (ids.isNotEmpty() && !config.usesPolling) restoreEvents(ids)
  save()
  if (ids.isEmpty()) return
  if (config.usesPolling) startPolling() else stopPolling()
}

internal interface BluetoothAutomationPreferences {
  val config: Flow<BluetoothAutomationConfig>

  suspend fun setAssociationIds(ids: Set<Int>)

  suspend fun setPollIntervalSeconds(seconds: Int)
}

private val ASSOCIATION_IDS = stringSetPreferencesKey("key_bt_automation_association_ids_1")
private val POLL_INTERVAL = intPreferencesKey("key_bt_automation_poll_interval_1")
private val SYSTEM_EVENTS = booleanPreferencesKey("key_bt_automation_system_events_only_1")

private fun Preferences.systemEventsOnly(): Boolean =
    this[SYSTEM_EVENTS] ?: (this[ASSOCIATION_IDS] == null && this[POLL_INTERVAL] == null)

@Singleton
internal class DataStoreBluetoothAutomationPreferences
@Inject
constructor(private val store: DataStore<Preferences>) : BluetoothAutomationPreferences {

  override val config: Flow<BluetoothAutomationConfig> =
      store.data.map { values ->
            BluetoothAutomationConfig(
                associationIds = values[ASSOCIATION_IDS].orEmpty().mapNotNull { it.toIntOrNull() }.toSet(),
                pollIntervalSeconds =
                    values[POLL_INTERVAL]?.takeIf { it in BluetoothAutomationConfig.POLL_INTERVALS }
                        ?: BluetoothAutomationConfig.DEFAULT_POLL_SECONDS,
                systemEventsOnly = values.systemEventsOnly(),
            )
          }
          .distinctUntilChanged()

  override suspend fun setAssociationIds(ids: Set<Int>) {
    store.edit { values ->
      // Preserve the mode inferred from an older store before changing its selection.
      values[SYSTEM_EVENTS] = values.systemEventsOnly()
      values[ASSOCIATION_IDS] = ids.map(Int::toString).toSet()
    }
  }

  override suspend fun setPollIntervalSeconds(seconds: Int) {
    require(seconds in BluetoothAutomationConfig.MONITORING_OPTIONS)
    store.edit { values ->
      val systemEventsOnly = seconds == BluetoothAutomationConfig.SYSTEM_EVENTS_ONLY
      values[SYSTEM_EVENTS] = systemEventsOnly
      if (!systemEventsOnly) values[POLL_INTERVAL] = seconds
    }
  }
}

internal fun bluetoothAutomationMigration(context: Context): DataMigration<Preferences> =
    SharedPreferencesMigration(
        produceSharedPreferences = {
          context.getSharedPreferences("bluetooth_automation", Context.MODE_PRIVATE)
        },
        keysToMigrate = setOf("association_id", "association_ids", "poll_interval_seconds"),
        migrate = { old, current ->
          current.toMutablePreferences().apply {
            if (this[ASSOCIATION_IDS] == null) {
              this[ASSOCIATION_IDS] =
                  old.getStringSet("association_ids", null)
                      ?: old.getInt("association_id", -1).takeIf { it >= 0 }
                          ?.let { setOf(it.toString()) }.orEmpty()
            }
            if (this[POLL_INTERVAL] == null) {
              this[POLL_INTERVAL] =
                  old.getInt("poll_interval_seconds", BluetoothAutomationConfig.DEFAULT_POLL_SECONDS)
            }
          }
        },
    )
