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
import android.os.Build
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import io.github.senposage.wireguardtether.R
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.TIRAMISU])
class BluetoothAutomationDataStoreTest {

  @get:Rule val folder = TemporaryFolder()

  private val context = RuntimeEnvironment.getApplication()
  private val legacy = context.getSharedPreferences("bluetooth_automation", Context.MODE_PRIVATE)

  @Test
  fun bluetoothAutomationServicesAreDisabledBelowAndroid14() {
    assertFalse(context.resources.getBoolean(R.bool.bluetooth_automation_supported))
  }

  @Test
  fun migratesASelectedDeviceAndItsPollingInterval() = runTest {
    legacy.edit().putInt("association_id", 42).putInt("poll_interval_seconds", 30).commit()

    assertEquals(BluetoothAutomationConfig(setOf(42), 30, systemEventsOnly = false), preferences().config.first())
    assertFalse(legacy.contains("association_id"))
  }

  @Test
  fun anEmptyDeviceListOverridesAnOldSingleSelection() = runTest {
    legacy.edit().putInt("association_id", 42).putStringSet("association_ids", emptySet()).commit()

    assertEquals(BluetoothAutomationConfig(systemEventsOnly = false), preferences().config.first())
  }

  @Test
  fun migratesMultipleDevicesAndKeepsSettingUpdatesIndependent() = runTest {
    legacy.edit().putStringSet("association_ids", setOf("3", "7")).putInt("poll_interval_seconds", 99).commit()
    val preferences = preferences()

    assertEquals(BluetoothAutomationConfig(setOf(3, 7), systemEventsOnly = false), preferences.config.first())
    preferences.setPollIntervalSeconds(5)
    preferences.setAssociationIds(setOf(7))
    assertEquals(BluetoothAutomationConfig(setOf(7), 5, systemEventsOnly = false), preferences.config.first())
  }

  @Test
  fun eventsOnlyPreservesTheLastPollingIntervalAndSelectedDevices() = runTest {
    val preferences = preferences()
    preferences.setAssociationIds(setOf(3, 7))
    preferences.setPollIntervalSeconds(15)
    preferences.setPollIntervalSeconds(BluetoothAutomationConfig.SYSTEM_EVENTS_ONLY)

    val eventsOnly = preferences.config.first()
    assertEquals(BluetoothAutomationConfig(setOf(3, 7), 15, systemEventsOnly = true), eventsOnly)
    assertEquals(BluetoothAutomationConfig.SYSTEM_EVENTS_ONLY, eventsOnly.monitoringOption)
    assertFalse(eventsOnly.usesPolling)

    preferences.setPollIntervalSeconds(15)
    val polling = preferences.config.first()
    assertEquals(BluetoothAutomationConfig(setOf(3, 7), 15, systemEventsOnly = false), polling)
    assertEquals(15, polling.monitoringOption)
  }

  @Test
  fun anInvalidLegacyZeroIntervalDoesNotSelectEventsOnly() = runTest {
    legacy.edit().putInt("association_id", 42).putInt("poll_interval_seconds", 0).commit()

    assertEquals(BluetoothAutomationConfig(setOf(42), systemEventsOnly = false), preferences().config.first())
  }

  @Test
  fun rejectsAnUnsupportedMonitoringOptionWithoutSavingIt() = runTest {
    val preferences = preferences()
    assertFailsWith<IllegalArgumentException> { preferences.setPollIntervalSeconds(3) }
    assertEquals(BluetoothAutomationConfig(), preferences.config.first())
  }

  @Test
  fun aNewSelectionDefaultsToEventsAndKeepsThatModeWhenEdited() = runTest {
    val preferences = preferences()
    assertTrue(preferences.config.first().systemEventsOnly)
    preferences.setAssociationIds(setOf(4))
    assertEquals(BluetoothAutomationConfig(setOf(4)), preferences.config.first())

    preferences.setAssociationIds(setOf(5, 6))
    assertEquals(BluetoothAutomationConfig(setOf(5, 6)), preferences.config.first())
  }

  @Test
  fun existingImplicitPollingSurvivesChangesToTheSelection() = runTest {
    val store = store()
    store.edit { it[stringSetPreferencesKey("key_bt_automation_association_ids_1")] = setOf("8") }
    val preferences = DataStoreBluetoothAutomationPreferences(store)
    assertEquals(BluetoothAutomationConfig(setOf(8), systemEventsOnly = false), preferences.config.first())

    preferences.setAssociationIds(emptySet())
    preferences.setAssociationIds(setOf(9))
    assertEquals(BluetoothAutomationConfig(setOf(9), systemEventsOnly = false), preferences.config.first())
  }

  @Test
  fun anExistingIntervalWithoutASelectionKeepsPollingForTheNextDevice() = runTest {
    val store = store()
    store.edit { it[intPreferencesKey("key_bt_automation_poll_interval_1")] = 30 }
    val preferences = DataStoreBluetoothAutomationPreferences(store)

    preferences.setAssociationIds(setOf(10))
    assertEquals(BluetoothAutomationConfig(setOf(10), 30, systemEventsOnly = false), preferences.config.first())
  }

  private fun TestScope.preferences(): BluetoothAutomationPreferences =
      DataStoreBluetoothAutomationPreferences(store())

  private fun TestScope.store() =
      PreferenceDataStoreFactory.create(
          migrations = listOf(bluetoothAutomationMigration(context)),
          scope = backgroundScope,
          produceFile = { File(folder.root, "automation.preferences_pb") },
      )
}
