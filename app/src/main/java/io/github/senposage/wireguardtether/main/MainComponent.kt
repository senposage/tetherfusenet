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

package io.github.senposage.wireguardtether.main

import androidx.annotation.CheckResult
import io.github.senposage.wireguardtether.behavior.BehaviorComponent
import io.github.senposage.wireguardtether.connections.ConnectionComponent
import io.github.senposage.wireguardtether.core.ActivityScope
import io.github.senposage.wireguardtether.info.InfoComponent
import io.github.senposage.wireguardtether.qr.QRCodeComponent
import io.github.senposage.wireguardtether.settings.SettingsComponent
import io.github.senposage.wireguardtether.status.StatusComponent
import dagger.Subcomponent

@Subcomponent
@ActivityScope
internal interface MainComponent {

  @CheckResult fun plusBehavior(): BehaviorComponent.Factory

  @CheckResult fun plusStatus(): StatusComponent.Factory

  @CheckResult fun plusConnection(): ConnectionComponent.Factory

  @CheckResult fun plusInfo(): InfoComponent.Factory

  @CheckResult fun plusQR(): QRCodeComponent.Factory

  @CheckResult fun plusSettings(): SettingsComponent.Factory

  fun inject(activity: MainActivity)

  fun inject(injector: MainInjector)

  fun inject(permissionManager: PermissionManager)

  @Subcomponent.Factory
  interface Factory {

    @CheckResult fun create(): MainComponent
  }
}
