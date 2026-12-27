/*
 * Copyright 2026 pyamsoft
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

package com.pyamsoft.tetherfi.automation

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.UserManager
import com.pyamsoft.pydroid.util.AppDispatchers
import com.pyamsoft.tetherfi.ObjectGraph
import com.pyamsoft.tetherfi.core.AppCoroutineScope
import com.pyamsoft.tetherfi.core.Timber
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first

internal class BluetoothAutomationBootReceiver : BroadcastReceiver() {

  @Inject internal lateinit var preferences: BluetoothAutomationPreferences
  @Inject internal lateinit var appScope: AppCoroutineScope
  @Inject internal lateinit var dispatchers: AppDispatchers

  override fun onReceive(context: Context, intent: Intent) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA) return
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
        if (preferences.config.first().associationIds.isNotEmpty()) {
          BluetoothPollingService.start(application)
        }
      } catch (error: CancellationException) {
        throw error
      } catch (error: IllegalStateException) {
        Timber.e(error) { "Could not start Bluetooth polling after startup" }
      } catch (error: SecurityException) {
        Timber.e(error) { "Bluetooth polling permissions are missing after startup" }
      } catch (error: IOException) {
        Timber.e(error) { "Could not load Bluetooth automation settings after startup" }
      } finally {
        pending.finish()
      }
    }
  }
}
