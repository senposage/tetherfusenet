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
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.companion.CompanionDeviceManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import com.pyamsoft.pydroid.util.AppDispatchers
import io.github.senposage.wireguardtether.ObjectGraph
import io.github.senposage.wireguardtether.R
import io.github.senposage.wireguardtether.core.Timber
import io.github.senposage.wireguardtether.main.MainActivity
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
internal class BluetoothPollingService : Service() {

  @Inject internal lateinit var automation: BluetoothAutomation
  @Inject internal lateinit var controller: BluetoothAutomationController
  @Inject internal lateinit var reader: BluetoothConnectionReader
  @Inject internal lateinit var dispatchers: AppDispatchers

  private val scope = CoroutineScope(SupervisorJob())
  private var pollJob: Job? = null
  private var wakeLock: PowerManager.WakeLock? = null

  override fun onBind(intent: Intent?): IBinder? = null

  override fun onCreate() {
    super.onCreate()
    ObjectGraph.ApplicationScope.retrieve(this).inject(this)
  }

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    showMonitoringNotification(seconds = null)
    pollJob?.cancel()
    pollJob = scope.launch(context = dispatchers.main) { poll(startId) }
    return START_STICKY
  }

  private suspend fun poll(startId: Int) {
    try {
      val manager = getSystemService(CompanionDeviceManager::class.java)
      val config = automation.config.first()
      if (!config.usesPolling) {
        stopSelf(startId)
        return
      }
      if (config.associationIds.isEmpty()) {
        controller.onMonitoringUnavailable()
      } else if (manager != null) {
        automation.restoreObservations(manager, config.associationIds)
        val hasBluetoothPermission =
            ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) ==
                PackageManager.PERMISSION_GRANTED
        if (config.canPoll(hasBluetoothPermission)) {
          monitor(manager, config)
        } else {
          Timber.w { "Bluetooth polling is unavailable without Nearby devices permission" }
        }
      }
    } catch (error: SecurityException) {
      Timber.e(error) { "Bluetooth polling permission was revoked" }
    } catch (error: IOException) {
      Timber.e(error) { "Could not read Bluetooth polling settings" }
    }
    stopSelf(startId)
  }

  private suspend fun monitor(
      manager: CompanionDeviceManager,
      config: BluetoothAutomationConfig,
  ) {
    showMonitoringNotification(config.pollIntervalSeconds)

    // A foreground service alone does not keep its timer running when the CPU sleeps.
    if (wakeLock?.isHeld != true) {
      wakeLock =
          getSystemService(PowerManager::class.java)
              ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "$packageName:BluetoothPolling")
              ?.apply { acquire() }
    }

    val intervalMs = config.pollIntervalSeconds * 1_000L
    while (currentCoroutineContext().isActive) {
      val startedAt = SystemClock.elapsedRealtime()
      if (
          ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) !=
              PackageManager.PERMISSION_GRANTED
      ) {
        return
      }

      val ids = automation.config.first().associationIds
      val associations = automation.selected(manager, ids)
      val devices =
          associations.mapNotNull { association ->
            association.deviceMacAddress?.let { association.id to it }
          }.toMap()
      (ids - associations.map { it.id }.toSet()).forEach { controller.onRemoved(it) }
      if (devices.isEmpty()) return

      val revisions = controller.snapshotRevisions(devices.keys)
      val snapshot = reader.readConnections(devices.values)
      controller.applySnapshot(
          revisions,
          devices.mapValues { (_, address) -> snapshot[address] },
          legacyAudioSnapshot = Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA,
      )
      delay((intervalMs - (SystemClock.elapsedRealtime() - startedAt)).coerceAtLeast(1L))
    }
  }

  private fun showMonitoringNotification(seconds: Int?) {
    startForeground(
        NOTIFICATION_ID,
        notification(seconds),
        ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
    )
  }

  private fun notification(seconds: Int?): Notification {
    val manager = getSystemService(NotificationManager::class.java)
    manager.createNotificationChannel(
        NotificationChannel(
            CHANNEL_ID,
            getString(R.string.bluetooth_automation_title),
            NotificationManager.IMPORTANCE_LOW,
        ),
    )
    val openApp =
        PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    return Notification.Builder(this, CHANNEL_ID)
        .setSmallIcon(io.github.senposage.wireguardtether.service.R.drawable.ic_wifi_tethering_24)
        .setContentTitle(getString(R.string.bluetooth_automation_title))
        .setContentText(seconds?.let { getString(R.string.bluetooth_automation_polling, it) })
        .setContentIntent(openApp)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .build()
  }

  override fun onDestroy() {
    scope.cancel()
    wakeLock?.takeIf { it.isHeld }?.release()
    wakeLock = null
    super.onDestroy()
  }

  companion object {
    private const val CHANNEL_ID = "bluetooth_automation_polling"
    private const val NOTIFICATION_ID = 4102

    fun start(context: Context) {
      ContextCompat.startForegroundService(
          context,
          Intent(context, BluetoothPollingService::class.java),
      )
    }

    fun stop(context: Context) {
      context.stopService(Intent(context, BluetoothPollingService::class.java))
    }
  }
}
