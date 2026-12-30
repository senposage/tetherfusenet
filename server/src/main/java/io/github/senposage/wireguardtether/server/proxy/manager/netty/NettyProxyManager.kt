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

package io.github.senposage.wireguardtether.server.proxy.manager.netty

import android.net.Network
import androidx.annotation.CheckResult
import io.github.senposage.wireguardtether.core.Timber
import io.github.senposage.wireguardtether.server.broadcast.BroadcastNetworkStatus
import io.github.senposage.wireguardtether.server.lock.Locker
import io.github.senposage.wireguardtether.server.network.SocketBinder
import io.github.senposage.wireguardtether.server.proxy.manager.ProxyManager
import io.github.senposage.wireguardtether.server.proxy.session.netty.SuspendingNettyProxy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope

abstract class NettyProxyManager
protected constructor(
    private val socketBinder: SocketBinder,
    private val hostConnection: BroadcastNetworkStatus.ConnectionInfo.Connected,
    private val port: Int,
) : ProxyManager {

  final override suspend fun loop(
      lock: Locker.Lock,
      onOpened: suspend () -> Unit,
      onClosing: suspend () -> Unit,
      onClosed: () -> Unit,
      onError: suspend (Throwable) -> Unit,
  ) {
    val releaser = lock.acquire()

    try {
      socketBinder.withMobileDataNetworkActive { binder ->
        coroutineScope {
          val server =
              provideProxy(
                  hostName = hostConnection.hostName,
                  port = port,
                  onOpened = onOpened,
                  onClosing = onClosing,
                  onClosed = onClosed,
                  onError = onError,
                  resolveAndroidPreferredNetwork = { binder.preferredNetwork().value },
              )

          Timber.d { "Netty server started: ${hostConnection.hostName} $port" }
          server.start()
          Timber.d { "Netty server stopped" }
        }
      }
    } finally {
      Timber.d { "Wakelock released!" }
      releaser.release()
    }
  }

  @CheckResult
  protected abstract fun CoroutineScope.provideProxy(
      hostName: String,
      port: Int,
      onOpened: suspend () -> Unit,
      onClosing: suspend () -> Unit,
      onClosed: () -> Unit,
      onError: suspend (Throwable) -> Unit,
      resolveAndroidPreferredNetwork: () -> Network?,
  ): SuspendingNettyProxy
}
