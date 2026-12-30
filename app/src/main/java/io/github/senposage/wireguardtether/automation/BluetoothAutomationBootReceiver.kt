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

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.UserManager
import com.pyamsoft.pydroid.util.AppDispatchers
import io.github.senposage.wireguardtether.ObjectGraph
import io.github.senposage.wireguardtether.core.AppCoroutineScope
import io.github.senposage.wireguardtether.core.Timber
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.CancellationException

internal class BluetoothAutomationBootReceiver : BroadcastReceiver() {

  @Inject internal lateinit var automation: BluetoothAutomation
  @Inject internal lateinit var appScope: AppCoroutineScope
  @Inject internal lateinit var dispatchers: AppDispatchers

  override fun onReceive(context: Context, intent: Intent) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
    if (
        intent.action != Intent.ACTION_BOOT_COMPLETED &&
            intent.action != Intent.ACTION_MY_PACKAGE_REPLACED
    )
        return
    if (context.getSystemService(UserManager::class.java)?.isUserUnlocked != true) return
    val application = context.applicationContext as Application
    ObjectGraph.ApplicationScope.retrieve(application).inject(this)
    val pending = goAsync()
    appScope.launch(context = dispatchers.main) {
      try {
        automation.restoreAfterStartup()
      } catch (error: CancellationException) {
        throw error
      } catch (error: IllegalStateException) {
        Timber.e(error) { "Could not restore Bluetooth monitoring after startup" }
      } catch (error: SecurityException) {
        Timber.e(error) { "Bluetooth monitoring permissions are missing after startup" }
      } catch (error: IOException) {
        Timber.e(error) { "Could not load Bluetooth automation settings after startup" }
      } finally {
        pending.finish()
      }
    }
  }
}
