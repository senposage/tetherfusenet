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

import android.app.Service
import android.content.ComponentName
import android.content.ContextWrapper
import android.content.Intent
import android.os.Build
import android.os.IBinder
import com.pyamsoft.pydroid.core.createThreadEnforcer
import com.pyamsoft.pydroid.util.AppDispatchers
import com.pyamsoft.tetherfi.core.AppCoroutineScope
import com.pyamsoft.tetherfi.core.notification.NotificationErrorLauncher
import com.pyamsoft.tetherfi.server.broadcast.BroadcastNetworkStatus
import com.pyamsoft.tetherfi.server.broadcast.BroadcastStatus
import com.pyamsoft.tetherfi.server.lock.Locker
import com.pyamsoft.tetherfi.server.proxy.ProxyStatus
import com.pyamsoft.tetherfi.server.proxy.SharedProxy
import com.pyamsoft.tetherfi.server.status.RunningStatus
import com.pyamsoft.tetherfi.service.ServiceLauncher
import com.pyamsoft.tetherfi.service.prereq.HotspotRequirements
import com.pyamsoft.tetherfi.service.prereq.HotspotStartBlocker
import com.pyamsoft.tetherfi.service.tile.TileHandler
import kotlin.test.assertEquals
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.TIRAMISU])
@OptIn(ExperimentalCoroutinesApi::class)
class BluetoothAutomationControllerTest {

  @Test
  fun startupRestoresPollingForTheExistingSelection() = runController { controller, context, preferences ->
    val automation = BluetoothAutomation(context, preferences, controller, AppDispatchers.create())
    automation.restoreAfterStartup()

    assertEquals(listOf("start"), context.actions)
    assertEquals(10, preferences.config.value.pollIntervalSeconds)
  }

  @Test
  fun updatingThePollingIntervalStartsTheMonitorAfterSaving() =
      runController { controller, context, preferences ->
        val automation = BluetoothAutomation(context, preferences, controller, AppDispatchers.create())
        automation.setPollIntervalSeconds(30)

        assertEquals(listOf("start"), context.actions)
        assertEquals(30, preferences.config.value.pollIntervalSeconds)
      }

  @Test
  fun noSelectionCanSaveEventsOnlyWithoutStartingAService() =
      runController { controller, context, preferences ->
        preferences.setAssociationIds(emptySet())
        val automation = BluetoothAutomation(context, preferences, controller, AppDispatchers.create())
        automation.setPollIntervalSeconds(BluetoothAutomationConfig.SYSTEM_EVENTS_ONLY)
        automation.restoreAfterStartup()

        assertEquals(emptyList(), context.actions)
        assertEquals(BluetoothAutomationConfig.SYSTEM_EVENTS_ONLY, preferences.config.value.monitoringOption)
      }

  @Test
  fun systemEventsStartAndStopSharingWithoutPolling() = runController { controller, context, _ ->
    controller.reportConnection(1, true)
    runCurrent()
    assertEquals(listOf("start"), context.actions)

    controller.reportConnection(1, false)
    runCurrent()
    advanceTimeBy(2_000)
    runCurrent()
    assertEquals(listOf("start", "stop"), context.actions)
  }

  @Test
  fun aLiveDisconnectWinsOverAnOlderPoll() = runController { controller, context, _ ->
    val revisions = controller.snapshotRevisions(setOf(1))
    controller.updateConnection(1, false)
    controller.applySnapshot(revisions, mapOf(1 to true))
    runCurrent()

    assertEquals(emptyList(), context.actions)
  }

  @Test
  fun handoffWaitsForTheDisconnectGracePeriod() = runController { controller, context, _ ->
    controller.updateConnection(1, true)
    runCurrent()
    controller.updateConnection(2, true)
    controller.updateConnection(1, false)
    runCurrent()
    advanceTimeBy(1_999)
    runCurrent()
    assertEquals(listOf("start"), context.actions)

    advanceTimeBy(1)
    runCurrent()
    assertEquals(listOf("start", "stop", "start"), context.actions)
  }

  @Test
  fun reconnectRestartsSharingAfterThePreviousServiceFinishesCleanup() =
      runController { controller, context, _ ->
        controller.updateConnection(1, true)
        runCurrent()
        context.launcher.onForegroundCreated()
        context.broadcast.set(RunningStatus.Running)
        context.launcher.stopForeground()
        context.broadcast.set(RunningStatus.Stopping)

        controller.updateConnection(1, false)
        controller.updateConnection(1, true)
        runCurrent()
        assertEquals(listOf("start", "stop"), context.actions)

        val cleanup = Job()
        context.launcher.onForegroundDestroyed(cleanup)
        context.broadcast.set(RunningStatus.NotRunning)
        runCurrent()
        assertEquals(listOf("start", "stop"), context.actions)

        cleanup.complete()
        runCurrent()
        assertEquals(listOf("start", "stop", "start"), context.actions)
      }

  @Test
  fun reconnectWaitsForHotspotTeardownWithoutWaitingForAClientToJoinWifi() =
      runController { controller, context, _ ->
        context.broadcast.set(RunningStatus.Stopping)
        controller.updateConnection(1, true)
        runCurrent()
        assertEquals(emptyList(), context.actions)

        // Bluetooth is still being polled while the start request waits on the old hotspot.
        controller.applySnapshot(controller.snapshotRevisions(setOf(1)), mapOf(1 to true))
        context.broadcast.set(RunningStatus.NotRunning)
        runCurrent()

        assertEquals(listOf("start"), context.actions)
      }

  @Test
  fun aPolledDisconnectCancelsAStartWaitingForHotspotTeardown() =
      runController { controller, context, _ ->
        context.broadcast.set(RunningStatus.Stopping)
        controller.updateConnection(1, true)
        runCurrent()
        controller.applySnapshot(controller.snapshotRevisions(setOf(1)), mapOf(1 to false))

        context.broadcast.set(RunningStatus.NotRunning)
        runCurrent()
        assertEquals(emptyList(), context.actions)

        controller.updateConnection(1, true)
        runCurrent()
        assertEquals(listOf("start"), context.actions)
      }

  @Test
  fun removingADeviceWhileReadinessIsCheckedPreventsTheStart() = runTest {
    val readiness = CompletableDeferred<Unit>()
    withController(requirements = {
      readiness.await()
      emptyList()
    }) { controller, context, preferences ->
      controller.updateConnection(1, true)
      runCurrent()
      preferences.setAssociationIds(setOf(2))
      controller.onRemoved(1)
      readiness.complete(Unit)
      runCurrent()

      assertEquals(emptyList(), context.actions)
    }
  }

  private fun runController(
      test: suspend TestScope.(BluetoothAutomationController, RecordingContext, FakePreferences) -> Unit,
  ) = runTest { withController(requirements = { emptyList() }, test) }

  private suspend fun TestScope.withController(
      requirements: suspend () -> Collection<HotspotStartBlocker>,
      test: suspend TestScope.(BluetoothAutomationController, RecordingContext, FakePreferences) -> Unit,
  ) {
    Dispatchers.setMain(StandardTestDispatcher(testScheduler))
    try {
      val context = RecordingContext()
      val preferences = FakePreferences()
      val dispatchers = AppDispatchers.create()
      val controller =
          BluetoothAutomationController(
              context = context,
              preferences = preferences,
              presence = BluetoothPresence(),
              serviceLauncher = context.launcher,
              requirements =
                  object : HotspotRequirements {
                    override suspend fun blockers() = requirements()
                  },
              tileHandler =
                  TileHandler(
                      createThreadEnforcer(debug = false),
                      IdleNetwork(context.broadcast),
                      IdleProxy,
                      dispatchers,
                  ),
              errorLauncher =
                  object : NotificationErrorLauncher {
                    override suspend fun showError(throwable: Throwable) = throw throwable

                    override suspend fun hideError() = Unit
                  },
              appScope = AppCoroutineScope(backgroundScope),
              dispatchers = dispatchers,
          )
      test(controller, context, preferences)
    } finally {
      Dispatchers.resetMain()
    }
  }

  private class FakePreferences : BluetoothAutomationPreferences {
    override val config = MutableStateFlow(BluetoothAutomationConfig(setOf(1, 2)))

    override suspend fun setAssociationIds(ids: Set<Int>) {
      config.value = config.value.copy(associationIds = ids)
    }

    override suspend fun setPollIntervalSeconds(seconds: Int) {
      val eventsOnly = seconds == BluetoothAutomationConfig.SYSTEM_EVENTS_ONLY
      val interval = if (eventsOnly) config.value.pollIntervalSeconds else seconds
      config.value = config.value.copy(pollIntervalSeconds = interval, systemEventsOnly = eventsOnly)
    }
  }

  private class RecordingContext : ContextWrapper(RuntimeEnvironment.getApplication()) {
    val actions = mutableListOf<String>()
    val broadcast = BroadcastStatus()
    val launcher = ServiceLauncher(this, TestService::class.java, broadcast, ProxyStatus())

    override fun startForegroundService(intent: Intent): ComponentName? {
      actions.add("start")
      return intent.component
    }

    override fun stopService(intent: Intent): Boolean {
      actions.add("stop")
      return true
    }
  }

  private class TestService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null
  }

  private class IdleNetwork(private val broadcast: BroadcastStatus) : BroadcastNetworkStatus {
    override fun getCurrentStatus() = broadcast.get()
    override fun onStatusChanged() = broadcast.onStatus()
    override fun onGroupInfoChanged() = flowOf(BroadcastNetworkStatus.GroupInfo.Empty)
    override fun onConnectionInfoChanged() = flowOf(BroadcastNetworkStatus.ConnectionInfo.Empty)
  }

  private object IdleProxy : SharedProxy {
    override fun getCurrentStatus() = RunningStatus.NotRunning
    override fun onStatusChanged() = flowOf(RunningStatus.NotRunning)
    override suspend fun start(
        lock: Locker.Lock,
        connectionStatus: Flow<BroadcastNetworkStatus.ConnectionInfo>,
    ) = Unit
  }
}
