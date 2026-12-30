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

import androidx.activity.ComponentActivity
import com.pyamsoft.pydroid.ui.inject.ComposableInjector
import io.github.senposage.wireguardtether.ObjectGraph
import io.github.senposage.wireguardtether.automation.BluetoothAutomation
import io.github.senposage.wireguardtether.core.AppDevEnvironment
import io.github.senposage.wireguardtether.server.prereq.permission.PermissionGuard
import javax.inject.Inject

internal class SettingsInjector @Inject internal constructor() : ComposableInjector() {

  @JvmField @Inject internal var appEnvironment: AppDevEnvironment? = null
  @JvmField @Inject internal var bluetoothAutomation: BluetoothAutomation? = null
  @JvmField @Inject internal var phoneDiagnostics: PhoneDiagnostics? = null
  @JvmField @Inject internal var sharingPermissions: PermissionGuard? = null

  override fun onInject(activity: ComponentActivity) {
    ObjectGraph.ActivityScope.retrieve(activity).plusSettings().create().inject(this)
  }

  override fun onDispose() {
    appEnvironment = null
    bluetoothAutomation = null
    phoneDiagnostics = null
    sharingPermissions = null
  }
}
