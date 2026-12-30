package io.github.senposage.wireguardtether.automation

import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import org.junit.Test

class BluetoothMonitoringModeTest {

  @Test
  fun pollingNeedsASelectionAndNearbyDevicesPermission() {
    val polling = BluetoothAutomationConfig(setOf(8), systemEventsOnly = false)
    assertTrue(polling.canPoll(hasBluetoothPermission = true))
    assertFalse(polling.canPoll(hasBluetoothPermission = false))
    assertFalse(polling.copy(associationIds = emptySet()).canPoll(hasBluetoothPermission = true))
    assertFalse(polling.copy(systemEventsOnly = true).canPoll(hasBluetoothPermission = true))
  }

  @Test
  fun noDevicesSavesWithoutStartingMonitoring() = runTest {
    val calls = mutableListOf<String>()
    applyBluetoothMonitoringMode(
        BluetoothAutomationConfig(systemEventsOnly = true),
        save = { calls.add("save") },
        restoreEvents = { error("No devices should be observed") },
        startPolling = { error("Polling should not start") },
        stopPolling = { error("No polling mode should be changed") },
    )

    assertEquals(listOf("save"), calls)
  }

  @Test
  fun pollingSavesBeforeStartingTheService() = runTest {
    val calls = mutableListOf<String>()
    applyBluetoothMonitoringMode(
        BluetoothAutomationConfig(setOf(8), systemEventsOnly = false),
        save = { calls.add("save") },
        restoreEvents = { error("The polling service restores observations itself") },
        startPolling = { calls.add("start polling") },
        stopPolling = { error("Polling should not stop") },
    )

    assertEquals(listOf("save", "start polling"), calls)
  }

  @Test
  fun systemEventsRestoresEverySelectedDeviceBeforeDisablingPolling() = runTest {
    val ids = setOf(7, 8)
    val calls = mutableListOf<String>()
    applyBluetoothMonitoringMode(
        BluetoothAutomationConfig(ids, systemEventsOnly = true),
        save = { calls.add("save") },
        restoreEvents = { observed ->
          assertEquals(ids, observed)
          calls.add("observe")
        },
        startPolling = { error("System events should not start polling") },
        stopPolling = { calls.add("stop polling") },
    )

    assertEquals(listOf("observe", "save", "stop polling"), calls)
  }

  @Test
  fun aFailedObserverRegistrationKeepsThePreviousMode() = runTest {
    val failure = IllegalStateException("Companion Device Manager unavailable")
    val thrown =
        assertFailsWith<IllegalStateException> {
          applyBluetoothMonitoringMode(
              BluetoothAutomationConfig(setOf(8), systemEventsOnly = true),
              save = { error("Failed observation must not save events-only mode") },
              restoreEvents = { throw failure },
              startPolling = { error("Polling should not restart") },
              stopPolling = { error("Existing polling should keep running") },
          )
        }
    assertEquals(failure, thrown)
  }
}
