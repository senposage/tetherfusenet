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

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.companion.AssociationInfo
import android.companion.AssociationRequest
import android.companion.BluetoothDeviceFilter
import android.companion.CompanionDeviceManager
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pyamsoft.tetherfi.R
import com.pyamsoft.tetherfi.core.Timber
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch

@Composable
@RequiresApi(Build.VERSION_CODES.BAKLAVA)
internal fun BluetoothAutomationSettings(automation: BluetoothAutomation) {
  val context = LocalContext.current
  if (!context.packageManager.hasSystemFeature(PackageManager.FEATURE_COMPANION_DEVICE_SETUP)) {
    return
  }
  val manager =
      remember(context) { context.getSystemService(CompanionDeviceManager::class.java) } ?: return
  val scope = rememberCoroutineScope()
  var selected by remember(manager, automation) { mutableStateOf<List<AssociationInfo>>(emptyList()) }
  var choosing by rememberSaveable { mutableStateOf(false) }
  var replacingId by rememberSaveable { mutableStateOf<Int?>(null) }
  var errorMessage by rememberSaveable { mutableStateOf<Int?>(null) }
  var saving by remember { mutableStateOf(false) }
  var hasPollingPermission by remember(context) {
    mutableStateOf(
        ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) ==
            PackageManager.PERMISSION_GRANTED,
    )
  }
  val config by
      remember(automation) {
            automation.config.catch { error ->
              if (error !is IOException) throw error
              Timber.e(error) { "Could not load Bluetooth automation settings" }
              errorMessage = R.string.bluetooth_automation_setup_failed
            }
          }
          .collectAsStateWithLifecycle(initialValue = null)
  val selectedIds = config?.associationIds
  var loadedIds by remember(manager) { mutableStateOf<Set<Int>?>(null) }
  val canEdit = selectedIds != null && selectedIds == loadedIds && !choosing && !saving
  val pollSeconds = config?.monitoringOption ?: BluetoothAutomationConfig.DEFAULT_POLL_SECONDS

  LaunchedEffect(manager, automation, selectedIds) {
    try {
      selected = if (selectedIds == null) emptyList() else automation.selected(manager, selectedIds)
    } catch (error: SecurityException) {
      Timber.e(error) { "Could not load selected Bluetooth devices" }
      selected = emptyList()
      errorMessage = R.string.bluetooth_automation_permission_required
    }
    loadedIds = selectedIds
  }

  fun save(errorRes: Int, action: suspend () -> Unit) {
    saving = true
    errorMessage = null
    scope.launch {
      try {
        action()
      } catch (error: CancellationException) {
        throw error
      } catch (error: Exception) {
        Timber.e(error) { "Could not change Bluetooth automation settings" }
        errorMessage = errorRes
      } finally {
        saving = false
      }
    }
  }

  val picker =
      rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
          result ->
        choosing = false
        val replaceId = replacingId
        replacingId = null
        if (result.resultCode == Activity.RESULT_CANCELED) return@rememberLauncherForActivityResult

        val association =
            result.data?.getParcelableExtra(
                CompanionDeviceManager.EXTRA_ASSOCIATION,
                AssociationInfo::class.java,
            )
        if (result.resultCode != Activity.RESULT_OK || association == null) {
          errorMessage = R.string.bluetooth_automation_setup_failed
          return@rememberLauncherForActivityResult
        }

        save(R.string.bluetooth_automation_setup_failed) {
          automation.add(manager, association, replaceId)
        }
      }

  fun associate(device: BluetoothDevice) {
    choosing = true
    val request =
        AssociationRequest.Builder()
            .addDeviceFilter(BluetoothDeviceFilter.Builder().setAddress(device.address).build())
            .setSingleDevice(true)
            .build()
    try {
      manager.associate(
          request,
          context.mainExecutor,
          object : CompanionDeviceManager.Callback() {
            override fun onAssociationPending(intentSender: IntentSender) {
              picker.launch(IntentSenderRequest.Builder(intentSender).build())
            }

            @Suppress("OVERRIDE_DEPRECATION")
            override fun onFailure(error: CharSequence?) {
              choosing = false
              errorMessage = R.string.bluetooth_automation_setup_failed
            }
          },
      )
    } catch (error: RuntimeException) {
      Timber.e(error) { "Could not open Bluetooth device selection" }
      choosing = false
      errorMessage = R.string.bluetooth_automation_setup_failed
    }
  }

  fun choosePairedDevice() {
    val devices =
        try {
          val selectedAddresses = selected.mapNotNull { it.deviceMacAddress?.toString() }
          pairedDevices(context).filterNot { (device, _) ->
            selectedAddresses.any { it.equals(device.address, ignoreCase = true) }
          }
        } catch (error: SecurityException) {
          Timber.e(error) { "Could not read paired Bluetooth devices" }
          errorMessage = R.string.bluetooth_automation_permission_required
          return
        }
    if (devices.isEmpty()) {
      errorMessage =
          if (selected.isEmpty()) R.string.bluetooth_automation_no_devices
          else R.string.bluetooth_automation_no_more_devices
      return
    }
    AlertDialog.Builder(context)
        .setTitle(R.string.bluetooth_automation_choose)
        .setItems(devices.map { it.second }.toTypedArray()) { _, index ->
          associate(devices[index].first)
        }
        .setNegativeButton(android.R.string.cancel, null)
        .show()
  }

  val bluetoothPermission =
      rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        hasPollingPermission = allowed
        if (allowed) {
          choosePairedDevice()
        } else {
          errorMessage = R.string.bluetooth_automation_permission_required
        }
      }

  val pollingPermission =
      rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        hasPollingPermission = allowed
        if (allowed && config?.usesPolling == true) {
          save(R.string.bluetooth_automation_setup_failed) {
            automation.setPollIntervalSeconds(pollSeconds)
          }
        }
      }

  fun chooseDevice(replaceId: Int?) {
    replacingId = replaceId
    errorMessage = null
    if (
        ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) ==
            PackageManager.PERMISSION_GRANTED
    ) {
      choosePairedDevice()
    } else {
      bluetoothPermission.launch(Manifest.permission.BLUETOOTH_CONNECT)
    }
  }

  Column(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
      verticalArrangement = Arrangement.spacedBy(4.dp),
  ) {
    Text(
        stringResource(R.string.bluetooth_automation_title),
        style = MaterialTheme.typography.titleMedium,
    )
    Text(stringResource(R.string.bluetooth_automation_description))
    for (device in selected) {
      val name =
          remember(device, context) {
            device.displayName?.toString()
                ?: runCatching {
                  val address = device.deviceMacAddress?.toString()
                  pairedDevices(context)
                      .firstOrNull { it.first.address.equals(address, ignoreCase = true) }
                      ?.second
                }
                    .getOrNull()
          } ?: stringResource(R.string.bluetooth_automation_device)
      Text(name, style = MaterialTheme.typography.titleSmall)
      Row {
        TextButton(enabled = canEdit, onClick = { chooseDevice(device.id) }) {
          Text(stringResource(R.string.bluetooth_automation_change))
        }
        TextButton(
            enabled = canEdit,
            onClick = {
              save(R.string.bluetooth_automation_disable_failed) {
                automation.remove(manager, device.id)
              }
            },
        ) {
          Text(stringResource(R.string.bluetooth_automation_remove))
        }
      }
    }
    TextButton(enabled = canEdit, onClick = { chooseDevice(null) }) {
      Text(stringResource(R.string.bluetooth_automation_add))
    }
    if (selected.isNotEmpty()) {
      val intervals = BluetoothAutomationConfig.MONITORING_OPTIONS
      val labels =
          intervals.map {
            if (it == BluetoothAutomationConfig.SYSTEM_EVENTS_ONLY) {
              stringResource(R.string.bluetooth_automation_system_events)
            } else {
              stringResource(R.string.bluetooth_automation_poll_every, it)
            }
          }
      val selectedIndex = intervals.indexOf(pollSeconds)
      TextButton(
          enabled = canEdit,
          onClick = {
            AlertDialog.Builder(context)
                .setTitle(R.string.bluetooth_automation_poll_interval)
                .setSingleChoiceItems(labels.toTypedArray(), selectedIndex) { dialog, index ->
                  dialog.dismiss()
                  save(R.string.bluetooth_automation_setup_failed) {
                    automation.setPollIntervalSeconds(intervals[index])
                  }
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
          },
      ) {
        Text(labels[selectedIndex])
      }
      if (pollSeconds == BluetoothAutomationConfig.SYSTEM_EVENTS_ONLY) {
        Text(stringResource(R.string.bluetooth_automation_system_events_help))
      } else {
        if (!hasPollingPermission) {
          Text(stringResource(R.string.bluetooth_automation_poll_permission_help))
          TextButton(
              enabled = canEdit,
              onClick = { pollingPermission.launch(Manifest.permission.BLUETOOTH_CONNECT) },
          ) {
            Text(stringResource(R.string.bluetooth_automation_allow_polling))
          }
        }
        Text(stringResource(R.string.bluetooth_automation_poll_battery))
        TextButton(
            onClick = {
              context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            },
        ) {
          Text(stringResource(R.string.bluetooth_automation_battery_settings))
        }
      }
    }
    errorMessage?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
  }
}

@RequiresApi(Build.VERSION_CODES.S)
private fun pairedDevices(context: Context): List<Pair<BluetoothDevice, String>> {
  if (
      ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) !=
          PackageManager.PERMISSION_GRANTED
  ) {
    return emptyList()
  }
  return context
      .getSystemService(BluetoothManager::class.java)
      ?.adapter
      ?.bondedDevices
      .orEmpty()
      .map { device -> device to (device.name ?: device.address) }
      .sortedBy { it.second }
}
