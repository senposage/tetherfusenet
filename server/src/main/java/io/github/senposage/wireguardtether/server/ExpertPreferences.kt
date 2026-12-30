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

import androidx.annotation.CheckResult
import io.github.senposage.wireguardtether.server.broadcast.BroadcastType
import io.github.senposage.wireguardtether.server.network.PreferredNetwork
import kotlinx.coroutines.flow.Flow

interface ExpertPreferences {

  @CheckResult fun listenForSocketTimeout(): Flow<ServerSocketTimeout>

  fun setSocketTimeout(limit: ServerSocketTimeout)

  @CheckResult fun listenForBroadcastType(): Flow<BroadcastType>

  fun setBroadcastType(type: BroadcastType)

  @CheckResult fun listenForPreferredNetwork(): Flow<PreferredNetwork>

  fun setPreferredNetwork(network: PreferredNetwork)
}
