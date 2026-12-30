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
import com.pyamsoft.pydroid.bus.EventBus
import com.pyamsoft.pydroid.bus.EventConsumer
import io.github.senposage.wireguardtether.server.battery.BatteryOptimizer
import io.github.senposage.wireguardtether.server.battery.BatteryOptimizerImpl
import io.github.senposage.wireguardtether.server.clients.AllowedClients
import io.github.senposage.wireguardtether.server.clients.BlockedClientTracker
import io.github.senposage.wireguardtether.server.clients.BlockedClients
import io.github.senposage.wireguardtether.server.clients.ClientEditor
import io.github.senposage.wireguardtether.server.clients.ClientEraser
import io.github.senposage.wireguardtether.server.clients.ClientManagerImpl
import io.github.senposage.wireguardtether.server.clients.ClientResolver
import io.github.senposage.wireguardtether.server.clients.StartedClients
import io.github.senposage.wireguardtether.server.event.ServerShutdownEvent
import io.github.senposage.wireguardtether.server.lock.CPULocker
import io.github.senposage.wireguardtether.server.lock.Locker
import io.github.senposage.wireguardtether.server.lock.LockerImpl
import io.github.senposage.wireguardtether.server.lock.ScreenLocker
import io.github.senposage.wireguardtether.server.lock.WiFiLocker
import io.github.senposage.wireguardtether.server.network.AndroidSocketBinder
import io.github.senposage.wireguardtether.server.network.SocketBinder
import io.github.senposage.wireguardtether.server.prereq.background.BackgroundDataGuard
import io.github.senposage.wireguardtether.server.prereq.background.BackgroundDataGuardImpl
import io.github.senposage.wireguardtether.server.prereq.location.AndroidLocationChecker
import io.github.senposage.wireguardtether.server.prereq.location.LocationChecker
import io.github.senposage.wireguardtether.server.prereq.permission.PermissionGuard
import io.github.senposage.wireguardtether.server.prereq.permission.PermissionGuardImpl
import io.github.senposage.wireguardtether.server.prereq.vpn.AndroidVpnChecker
import io.github.senposage.wireguardtether.server.prereq.vpn.VpnChecker
import io.github.senposage.wireguardtether.server.prereq.wifi.AndroidWifiChecker
import io.github.senposage.wireguardtether.server.prereq.wifi.WifiChecker
import io.github.senposage.wireguardtether.server.proxy.AndroidSocketTagger
import io.github.senposage.wireguardtether.server.proxy.SharedProxy
import io.github.senposage.wireguardtether.server.proxy.SocketTagger
import io.github.senposage.wireguardtether.server.proxy.WifiSharedProxy
import io.github.senposage.wireguardtether.server.proxy.manager.ProxyManager
import io.github.senposage.wireguardtether.server.proxy.manager.factory.DefaultProxyManagerFactory
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.multibindings.IntoSet
import javax.inject.Singleton

@Module
abstract class ServerAppModule {

  @Binds
  @CheckResult
  internal abstract fun bindSocketTagger(impl: AndroidSocketTagger): SocketTagger

  @Binds
  @CheckResult
  internal abstract fun bindShutdownConsumer(
      impl: EventBus<ServerShutdownEvent>,
  ): EventConsumer<ServerShutdownEvent>

  // Prereqs
  @Binds
  @CheckResult
  internal abstract fun bindPermissionGuard(impl: PermissionGuardImpl): PermissionGuard

  @Binds
  @CheckResult
  internal abstract fun bindBackgroundDataGuard(impl: BackgroundDataGuardImpl): BackgroundDataGuard

  @Binds @CheckResult internal abstract fun bindVpnChecker(impl: AndroidVpnChecker): VpnChecker

  @Binds
  @CheckResult
  internal abstract fun bindLocationChecker(impl: AndroidLocationChecker): LocationChecker

  @Binds @CheckResult internal abstract fun bindWifiChecker(impl: AndroidWifiChecker): WifiChecker

  // OS level
  @Binds
  @CheckResult
  internal abstract fun bindBatteryOptimizer(impl: BatteryOptimizerImpl): BatteryOptimizer

  // Client tracking
  @Binds
  @CheckResult
  internal abstract fun bindBlockedClients(impl: ClientManagerImpl): BlockedClients

  @Binds @CheckResult internal abstract fun bindSeenClients(impl: ClientManagerImpl): AllowedClients

  @Binds @CheckResult internal abstract fun bindClientEraser(impl: ClientManagerImpl): ClientEraser

  @Binds @CheckResult internal abstract fun bindClientEditor(impl: ClientManagerImpl): ClientEditor

  @Binds
  @CheckResult
  internal abstract fun bindClientResolver(impl: ClientManagerImpl): ClientResolver

  @Binds
  @CheckResult
  internal abstract fun bindStartedClients(impl: ClientManagerImpl): StartedClients

  @Binds
  @CheckResult
  internal abstract fun bindBlockedClientTracker(impl: ClientManagerImpl): BlockedClientTracker

  // Proxy
  @Binds @CheckResult internal abstract fun bindProxy(impl: WifiSharedProxy): SharedProxy

  // Network Binder
  @Binds
  @CheckResult
  internal abstract fun bindNetworkBinder(impl: AndroidSocketBinder): SocketBinder

  @Binds
  @CheckResult
  @ServerInternalApi
  internal abstract fun bindProxyManagerFactory(
      impl: DefaultProxyManagerFactory,
  ): ProxyManager.Factory

  // Lockers
  @Binds
  @IntoSet
  @ServerInternalApi
  internal abstract fun bindScreenLocker(impl: ScreenLocker): Locker

  @Binds @IntoSet @ServerInternalApi internal abstract fun bindCPULocker(impl: CPULocker): Locker

  @Binds @IntoSet @ServerInternalApi internal abstract fun bindWiFiLocker(impl: WiFiLocker): Locker

  @Binds internal abstract fun bindLocker(impl: LockerImpl): Locker

  @Module
  companion object {

    @Provides
    @JvmStatic
    @Singleton
    internal fun provideShutdownEventBus(): EventBus<ServerShutdownEvent> {
      return EventBus.create()
    }
  }
}
