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
import android.os.Build
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.pyamsoft.tetherfi.R
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith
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
  fun bluetoothAutomationServicesAreDisabledBelowAndroid16() {
    assertFalse(context.resources.getBoolean(R.bool.bluetooth_automation_supported))
  }

  @Test
  fun migratesASelectedDeviceAndItsPollingInterval() = runTest {
    legacy.edit().putInt("association_id", 42).putInt("poll_interval_seconds", 30).commit()

    assertEquals(BluetoothAutomationConfig(setOf(42), 30), preferences().config.first())
    assertFalse(legacy.contains("association_id"))
  }

  @Test
  fun anEmptyDeviceListOverridesAnOldSingleSelection() = runTest {
    legacy.edit().putInt("association_id", 42).putStringSet("association_ids", emptySet()).commit()

    assertEquals(BluetoothAutomationConfig(), preferences().config.first())
  }

  @Test
  fun migratesMultipleDevicesAndKeepsSettingUpdatesIndependent() = runTest {
    legacy.edit().putStringSet("association_ids", setOf("3", "7")).putInt("poll_interval_seconds", 99).commit()
    val preferences = preferences()

    assertEquals(BluetoothAutomationConfig(setOf(3, 7)), preferences.config.first())
    preferences.setPollIntervalSeconds(5)
    preferences.setAssociationIds(setOf(7))
    assertEquals(BluetoothAutomationConfig(setOf(7), 5), preferences.config.first())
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
    assertEquals(BluetoothAutomationConfig(setOf(3, 7), 15), polling)
    assertEquals(15, polling.monitoringOption)
  }

  @Test
  fun anInvalidLegacyZeroIntervalDoesNotSelectEventsOnly() = runTest {
    legacy.edit().putInt("association_id", 42).putInt("poll_interval_seconds", 0).commit()

    assertEquals(BluetoothAutomationConfig(setOf(42)), preferences().config.first())
  }

  @Test
  fun rejectsAnUnsupportedMonitoringOptionWithoutSavingIt() = runTest {
    val preferences = preferences()
    assertFailsWith<IllegalArgumentException> { preferences.setPollIntervalSeconds(3) }
    assertEquals(BluetoothAutomationConfig(), preferences.config.first())
  }

  private fun TestScope.preferences(): BluetoothAutomationPreferences =
      DataStoreBluetoothAutomationPreferences(
          PreferenceDataStoreFactory.create(
              migrations = listOf(bluetoothAutomationMigration(context)),
              scope = backgroundScope,
              produceFile = { File(folder.root, "automation.preferences_pb") },
          ),
      )
}
