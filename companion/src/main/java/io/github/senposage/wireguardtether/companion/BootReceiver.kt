package io.github.senposage.wireguardtether.companion

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.util.Log
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

internal class BootReceiver : BroadcastReceiver() {
  @Inject internal lateinit var store: PairingStore
  @Inject internal lateinit var dispatchers: CompanionDispatchers

  override fun onReceive(context: Context, intent: Intent) {
    if (VpnService.prepare(context) != null) return
    val application = context.applicationContext as CompanionApp
    application.component.inject(this)
    val pending = goAsync()
    CoroutineScope(dispatchers.main).launch {
      try {
        if (withTimeoutOrNull(5_000L) { store.load() } != null) {
          CompanionVpnService.start(application)
        }
      } catch (e: CancellationException) {
        throw e
      } catch (e: IllegalStateException) {
        Log.w("TetherFuseCompanion", "Android deferred VPN start", e)
      } catch (e: IOException) {
        Log.w("TetherFuseCompanion", "Could not load the paired phone at startup", e)
      } finally {
        pending.finish()
      }
    }
  }
}
