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

import android.app.Service
import android.bluetooth.BluetoothDevice
import android.content.ComponentName
import android.content.ContextWrapper
import android.content.Intent
import android.os.Build
import android.os.IBinder
import com.pyamsoft.pydroid.core.createThreadEnforcer
import com.pyamsoft.pydroid.util.AppDispatchers
import io.github.senposage.wireguardtether.core.AppCoroutineScope
import io.github.senposage.wireguardtether.core.notification.NotificationErrorLauncher
import io.github.senposage.wireguardtether.server.broadcast.BroadcastNetworkStatus
import io.github.senposage.wireguardtether.server.broadcast.BroadcastStatus
import io.github.senposage.wireguardtether.server.lock.Locker
import io.github.senposage.wireguardtether.server.proxy.ProxyStatus
import io.github.senposage.wireguardtether.server.proxy.SharedProxy
import io.github.senposage.wireguardtether.server.status.RunningStatus
import io.github.senposage.wireguardtether.service.ServiceLauncher
import io.github.senposage.wireguardtether.service.prereq.HotspotRequirements
import io.github.senposage.wireguardtether.service.prereq.HotspotStartBlocker
import io.github.senposage.wireguardtether.service.tile.TileHandler
import io.github.senposage.wireguardtether.wireguard.ReleaseDiagnostics
import kotlin.test.assertEquals
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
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
    val dispatchers = AppDispatchers.create()
    val automation =
        BluetoothAutomation(context, preferences, controller, dispatchers, BluetoothConnectionReader(context, dispatchers))
    automation.restoreAfterStartup()

    assertEquals(listOf("start"), context.actions)
    assertEquals(10, preferences.config.value.pollIntervalSeconds)
  }

  @Test
  fun updatingThePollingIntervalStartsTheMonitorAfterSaving() =
      runController { controller, context, preferences ->
        val dispatchers = AppDispatchers.create()
        val automation =
            BluetoothAutomation(context, preferences, controller, dispatchers, BluetoothConnectionReader(context, dispatchers))
        automation.setPollIntervalSeconds(30)

        assertEquals(listOf("start"), context.actions)
        assertEquals(30, preferences.config.value.pollIntervalSeconds)
      }

  @Test
  fun noSelectionCanSaveEventsOnlyWithoutStartingAService() =
      runController { controller, context, preferences ->
        preferences.setAssociationIds(emptySet())
        val dispatchers = AppDispatchers.create()
        val automation =
            BluetoothAutomation(context, preferences, controller, dispatchers, BluetoothConnectionReader(context, dispatchers))
        automation.setPollIntervalSeconds(BluetoothAutomationConfig.SYSTEM_EVENTS_ONLY)
        automation.restoreAfterStartup()

        assertEquals(emptyList(), context.actions)
        assertEquals(BluetoothAutomationConfig.SYSTEM_EVENTS_ONLY, preferences.config.value.monitoringOption)
      }

  @Test
  fun lastBluetoothDiagnosticEventIgnoresUnselectedDevices() = runController { controller, _, _ ->
    controller.updateConnection(99, true)
    assertEquals(null, controller.lastBluetoothEvent.value)

    controller.updateConnection(1, true)
    assertEquals(ReleaseDiagnostics.BluetoothEvent.CONNECTED, controller.lastBluetoothEvent.value?.event)

    controller.updateConnection(99, false)
    assertEquals(ReleaseDiagnostics.BluetoothEvent.CONNECTED, controller.lastBluetoothEvent.value?.event)

    controller.updateConnection(1, false)
    assertEquals(ReleaseDiagnostics.BluetoothEvent.DISCONNECTED, controller.lastBluetoothEvent.value?.event)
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
  fun legacyLinksWaitForTheLastTransportThenHandOffToAnotherSelectedDevice() =
      runController { controller, context, _ ->
        controller.updateLink(99, BluetoothDevice.TRANSPORT_BREDR, true)
        runCurrent()
        assertEquals(emptyList(), context.actions)

        controller.updateLink(1, BluetoothDevice.TRANSPORT_BREDR, true)
        controller.updateLink(1, BluetoothDevice.TRANSPORT_LE, true)
        controller.updateLink(2, BluetoothDevice.TRANSPORT_LE, true)
        runCurrent()
        assertEquals(listOf("start"), context.actions)

        controller.updateLink(1, BluetoothDevice.TRANSPORT_LE, false)
        advanceTimeBy(2_001)
        runCurrent()
        assertEquals(listOf("start"), context.actions)

        controller.updateLink(1, BluetoothDevice.TRANSPORT_BREDR, false)
        runCurrent()
        advanceTimeBy(2_001)
        runCurrent()
        assertEquals(listOf("start", "stop", "start"), context.actions)
      }

  @Test
  fun legacyBootSnapshotSeedsAnAlreadyConnectedClassicAudioLink() =
      runController { controller, context, _ ->
        val revisions = controller.snapshotRevisions(setOf(1))
        controller.applySnapshot(revisions, mapOf(1 to true), legacyAudioSnapshot = true)
        runCurrent()
        assertEquals(listOf("start"), context.actions)

        controller.updateLink(1, BluetoothDevice.TRANSPORT_LE, false)
        advanceTimeBy(2_001)
        runCurrent()
        assertEquals(listOf("start"), context.actions)

        controller.updateLink(1, BluetoothDevice.TRANSPORT_BREDR, false)
        runCurrent()
        advanceTimeBy(2_001)
        runCurrent()
        assertEquals(listOf("start", "stop"), context.actions)
      }

  @Test
  fun legacyAudioSnapshotCannotRestoreAClassicLinkAfterItDisconnects() =
      runController { controller, context, _ ->
        controller.updateLink(1, BluetoothDevice.TRANSPORT_BREDR, true)
        controller.updateLink(1, BluetoothDevice.TRANSPORT_LE, true)
        runCurrent()
        val beforeDisconnect = controller.snapshotRevisions(setOf(1))

        controller.updateLink(1, BluetoothDevice.TRANSPORT_BREDR, false)
        controller.applySnapshot(beforeDisconnect, mapOf(1 to true), legacyAudioSnapshot = true)
        val afterDisconnect = controller.snapshotRevisions(setOf(1))
        controller.applySnapshot(afterDisconnect, mapOf(1 to true), legacyAudioSnapshot = true)
        controller.updateLink(1, BluetoothDevice.TRANSPORT_LE, false)
        advanceTimeBy(2_001)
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
    val appJob = SupervisorJob(backgroundScope.coroutineContext[Job])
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
              appScope = AppCoroutineScope(CoroutineScope(backgroundScope.coroutineContext + appJob)),
              dispatchers = dispatchers,
          )
      test(controller, context, preferences)
    } finally {
      appJob.cancelAndJoin()
      Dispatchers.resetMain()
    }
  }

  private class FakePreferences : BluetoothAutomationPreferences {
    override val config = MutableStateFlow(BluetoothAutomationConfig(setOf(1, 2), systemEventsOnly = false))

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
