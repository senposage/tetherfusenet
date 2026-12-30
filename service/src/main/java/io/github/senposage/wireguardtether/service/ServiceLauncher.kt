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

package io.github.senposage.wireguardtether.service

import android.app.Service
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import io.github.senposage.wireguardtether.core.Timber
import io.github.senposage.wireguardtether.server.broadcast.BroadcastStatus
import io.github.senposage.wireguardtether.server.proxy.ProxyStatus
import io.github.senposage.wireguardtether.server.status.RunningStatus
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import org.jetbrains.annotations.VisibleForTesting

@Singleton
class ServiceLauncher
@Inject
@VisibleForTesting
constructor(
    private val context: Context,
    private val foregroundServiceClass: Class<out Service>,
    private val wiDiStatus: BroadcastStatus,
    private val proxyStatus: ProxyStatus,
) {

  private val foregroundService by lazy { Intent(context, foregroundServiceClass) }
  private var bluetoothOwned = false
  private var manuallyStarted = false
  private var foregroundCreated = false
  private var foregroundShutdown: CompletableDeferred<Unit>? = null

  /** Start the service */
  @Synchronized
  fun startForeground() {
    Timber.d { "Start Foreground Service!" }
    ContextCompat.startForegroundService(context, foregroundService)
    bluetoothOwned = false
    manuallyStarted = true
  }

  /** Start a session that will be stopped when its selected Bluetooth device disconnects. */
  @Synchronized
  fun startForegroundFromBluetooth() {
    if (manuallyStarted || bluetoothOwned || foregroundCreated || isForegroundStopping()) return
    ContextCompat.startForegroundService(context, foregroundService)
    bluetoothOwned = true
  }

  @Synchronized
  fun stopForegroundFromBluetooth() {
    if (!bluetoothOwned) return
    requestForegroundStop()
  }

  @Synchronized fun isBluetoothOwned(): Boolean = bluetoothOwned

  @Synchronized
  fun isForegroundStopping(): Boolean =
      foregroundShutdown?.isCompleted == false || wiDiStatus.get() == RunningStatus.Stopping

  suspend fun awaitForegroundShutdown() {
    do {
      val pending = synchronized(this) { foregroundShutdown }
      pending?.await()
      // This is the host's Wi-Fi Direct service state. It does not depend on clients joining.
      wiDiStatus.onStatus().first { it != RunningStatus.Stopping }
    } while (isForegroundStopping())
  }

  /** Stop the service */
  @Synchronized
  fun stopForeground() {
    requestForegroundStop()
  }

  private fun requestForegroundStop() {
    Timber.d { "Stop Foreground Service!" }
    val requestedShutdown =
        if (foregroundCreated && foregroundShutdown?.isCompleted != false) {
          CompletableDeferred<Unit>().also { foregroundShutdown = it }
        } else {
          null
        }
    try {
      if (!context.stopService(foregroundService)) requestedShutdown?.complete(Unit)
    } catch (error: RuntimeException) {
      requestedShutdown?.complete(Unit)
      throw error
    }
    bluetoothOwned = false
    manuallyStarted = false
  }

  @Synchronized
  fun onForegroundCreated() {
    foregroundCreated = true
  }

  @Synchronized
  fun onForegroundDestroyed(cleanup: Job? = null) {
    foregroundCreated = false
    bluetoothOwned = false
    manuallyStarted = false
    val shutdown =
        foregroundShutdown?.takeUnless { it.isCompleted }
            ?: cleanup?.takeUnless { it.isCompleted }?.let {
              CompletableDeferred<Unit>().also { foregroundShutdown = it }
            }
            ?: return
    if (cleanup == null) shutdown.complete(Unit)
    else cleanup.invokeOnCompletion { shutdown.complete(Unit) }
  }

  /** If the hotspot is in error state, we reset it so that it can start again */
  fun resetError() {
    stopForeground()

    // Reset status after shutdown
    Timber.d { "Resetting network Status" }
    wiDiStatus.set(RunningStatus.NotRunning, clearError = true)
    proxyStatus.set(RunningStatus.NotRunning, clearError = true)
  }
}
