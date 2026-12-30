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

import android.companion.CompanionDeviceService
import android.companion.DevicePresenceEvent
import android.os.Build
import androidx.annotation.RequiresApi
import io.github.senposage.wireguardtether.ObjectGraph
import javax.inject.Inject

@RequiresApi(Build.VERSION_CODES.BAKLAVA)
internal class BluetoothAutomationService : CompanionDeviceService() {

  @Inject internal lateinit var controller: BluetoothAutomationController

  override fun onCreate() {
    super.onCreate()
    ObjectGraph.ApplicationScope.retrieve(this).inject(this)
  }

  override fun onDevicePresenceEvent(event: DevicePresenceEvent) {
    when (event.event) {
      DevicePresenceEvent.EVENT_BT_CONNECTED -> controller.reportConnection(event.associationId, true)
      DevicePresenceEvent.EVENT_BT_DISCONNECTED -> controller.reportConnection(event.associationId, false)
    }
  }
}
