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

package io.github.senposage.wireguardtether.server

import com.pyamsoft.pydroid.util.AppDispatchers
import io.github.senposage.wireguardtether.core.AppCoroutineScope
import io.github.senposage.wireguardtether.core.Timber
import io.github.senposage.wireguardtether.server.broadcast.BroadcastStatus
import io.github.senposage.wireguardtether.server.proxy.ProxyStatus
import io.github.senposage.wireguardtether.server.status.RunningStatus
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ServerStopBroadcaster
@Inject
internal constructor(
    private val appScope: AppCoroutineScope,
    private val proxy: ProxyStatus,
    private val wifiDirect: BroadcastStatus,
    private val dispatchers: AppDispatchers,
) {

  private fun beforeStop() {
    Timber.d { "Mark hotspot stopping" }
    proxy.set(RunningStatus.Stopping)
    wifiDirect.set(RunningStatus.Stopping)
  }

  fun prepareStop(onStopped: () -> Unit) {
    appScope.launch(context = dispatchers.default) {
      try {
        beforeStop()
      } finally {
        onStopped()
      }
    }
  }
}
