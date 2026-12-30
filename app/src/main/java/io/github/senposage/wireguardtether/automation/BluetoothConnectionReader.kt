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
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.net.MacAddress
import android.os.Build
import androidx.annotation.RequiresPermission
import com.pyamsoft.pydroid.util.AppDispatchers
import io.github.senposage.wireguardtether.core.Timber
import javax.inject.Inject
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal class BluetoothConnectionReader
@Inject
constructor(private val context: Context, private val dispatchers: AppDispatchers) {

  private val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter

  /** A missing or null result means Bluetooth could not answer for that device. */
  @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
  suspend fun readConnections(addresses: Collection<MacAddress>): Map<MacAddress, Boolean?> =
      withContext(dispatchers.io) {
        val radio = adapter ?: return@withContext emptyMap()
        try {
          when (radio.state) {
            BluetoothAdapter.STATE_OFF -> addresses.associateWith { false }
            BluetoothAdapter.STATE_ON -> {
              if (
                  Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA &&
                      Build.VERSION.SDK_INT_FULL >= Build.VERSION_CODES_FULL.BAKLAVA_1
              ) {
                addresses.associateWith { address ->
                  val device = radio.getRemoteDevice(address.toByteArray())
                  device.isConnected(BluetoothDevice.TRANSPORT_BREDR) ||
                      device.isConnected(BluetoothDevice.TRANSPORT_LE)
                }
              } else {
                readAudioProfiles(radio, addresses)
              }
            }
            else -> emptyMap()
          }
        } catch (error: SecurityException) {
          Timber.e(error) { "Cannot read the Bluetooth connection" }
          emptyMap()
        }
      }

  // Audio profiles can recover a classic link that was already up before an ACL broadcast.
  @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
  private suspend fun readAudioProfiles(
      adapter: BluetoothAdapter,
      addresses: Collection<MacAddress>,
  ): Map<MacAddress, Boolean?> = coroutineScope {
    val results =
        listOf(BluetoothProfile.HEADSET, BluetoothProfile.A2DP)
            .map { profile ->
              async {
                withTimeoutOrNull(PROFILE_TIMEOUT_MS) { readProfile(adapter, profile) }
              }
            }
            .awaitAll()
    addresses.associateWith { address ->
      val text = address.toString()
      when {
        results.any { profile -> profile?.any { it.equals(text, ignoreCase = true) } == true } ->
            true
        // On Android 14 and 15 an ACL link can outlive its audio profile.
        Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA || results.any { it == null } -> null
        else -> false
      }
    }
  }

  @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
  private suspend fun readProfile(
      adapter: BluetoothAdapter,
      profile: Int,
  ): List<String>? {
    val result = CompletableDeferred<List<String>?>()
    val listener =
        object : BluetoothProfile.ServiceListener {
          override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
            val connected =
                try {
                  proxy.connectedDevices.map { it.address }
                } catch (error: SecurityException) {
                  Timber.e(error) { "Cannot read a Bluetooth audio profile" }
                  null
                } finally {
                  adapter.closeProfileProxy(profile, proxy)
                }
            result.complete(connected)
          }

          override fun onServiceDisconnected(profile: Int) {
            result.complete(null)
          }
        }
    if (!adapter.getProfileProxy(context, listener, profile)) {
      return null
    }
    return result.await()
  }

  private companion object {
    private const val PROFILE_TIMEOUT_MS = 2_000L
  }
}
