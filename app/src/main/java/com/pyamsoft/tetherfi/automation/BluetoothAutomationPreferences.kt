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
import androidx.datastore.core.DataMigration
import androidx.datastore.core.DataStore
import androidx.datastore.migrations.SharedPreferencesMigration
import androidx.datastore.preferences.core.Preferences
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
) {
  companion object {
    const val DEFAULT_POLL_SECONDS = 10
    val POLL_INTERVALS = listOf(5, DEFAULT_POLL_SECONDS, 15, 30, 60)
  }
}

internal interface BluetoothAutomationPreferences {
  val config: Flow<BluetoothAutomationConfig>

  suspend fun setAssociationIds(ids: Set<Int>)

  suspend fun setPollIntervalSeconds(seconds: Int)
}

private val ASSOCIATION_IDS = stringSetPreferencesKey("key_bt_automation_association_ids_1")
private val POLL_INTERVAL = intPreferencesKey("key_bt_automation_poll_interval_1")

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
            )
          }
          .distinctUntilChanged()

  override suspend fun setAssociationIds(ids: Set<Int>) {
    store.edit { it[ASSOCIATION_IDS] = ids.map(Int::toString).toSet() }
  }

  override suspend fun setPollIntervalSeconds(seconds: Int) {
    require(seconds in BluetoothAutomationConfig.POLL_INTERVALS)
    store.edit { it[POLL_INTERVAL] = seconds }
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
