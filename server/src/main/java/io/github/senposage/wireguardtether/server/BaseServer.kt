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

import io.github.senposage.wireguardtether.server.status.RunningStatus
import io.github.senposage.wireguardtether.server.status.StatusBroadcast
import kotlinx.coroutines.flow.Flow

internal abstract class BaseServer
protected constructor(
    protected val status: StatusBroadcast,
) : Server {

  init {
    status.set(RunningStatus.NotRunning)
  }

  final override fun onStatusChanged(): Flow<RunningStatus> {
    return status.onStatus()
  }

  override fun getCurrentStatus(): RunningStatus {
    return status.get()
  }
}
