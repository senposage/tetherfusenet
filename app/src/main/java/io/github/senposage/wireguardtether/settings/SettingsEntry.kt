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

package io.github.senposage.wireguardtether.settings

import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.pyamsoft.pydroid.ui.inject.rememberComposableInjector
import com.pyamsoft.pydroid.ui.util.rememberNotNull
import io.github.senposage.wireguardtether.R
import io.github.senposage.wireguardtether.automation.BluetoothAutomationSettings
import io.github.senposage.wireguardtether.wireguard.R as WireGuardResources
import io.github.senposage.wireguardtether.wireguard.showReleaseDiagnostics
import java.io.IOException
import kotlinx.coroutines.launch

@Composable
fun SettingsEntry(
    modifier: Modifier = Modifier,
    topPadding: Dp,
    lazyListState: LazyListState,
) {
  val component = rememberComposableInjector { SettingsInjector() }
  val appEnvironment = rememberNotNull(component.appEnvironment)
  val bluetoothAutomation = rememberNotNull(component.bluetoothAutomation)
  val diagnostics = rememberNotNull(component.phoneDiagnostics)
  val sharingPermissions = rememberNotNull(component.sharingPermissions)
  val context = LocalContext.current
  val scope = rememberCoroutineScope()

  SettingsScreen(
      modifier = modifier,
      topPadding = topPadding,
      appEnvironment = appEnvironment,
      listState = lazyListState,
      diagnostics = {
        OutlinedButton(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            onClick = {
              scope.launch {
                try {
                  showReleaseDiagnostics(context, diagnostics.snapshot().render())
                } catch (_: IOException) {
                  Toast.makeText(context, R.string.release_diagnostics_unavailable, Toast.LENGTH_SHORT).show()
                }
              }
            },
        ) {
          Text(stringResource(WireGuardResources.string.release_diagnostics))
        }
      },
      bluetoothAutomation =
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            { BluetoothAutomationSettings(bluetoothAutomation, sharingPermissions.requiredPermissions) }
          } else {
            null
          },
  )
}
