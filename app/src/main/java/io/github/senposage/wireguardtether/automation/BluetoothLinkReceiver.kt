package io.github.senposage.wireguardtether.automation

import android.app.Application
import android.bluetooth.BluetoothDevice
import android.companion.CompanionDeviceManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.MacAddress
import android.os.Build
import androidx.annotation.RequiresApi
import com.pyamsoft.pydroid.util.AppDispatchers
import io.github.senposage.wireguardtether.ObjectGraph
import io.github.senposage.wireguardtether.core.AppCoroutineScope
import io.github.senposage.wireguardtether.core.Timber
import java.io.IOException
import javax.inject.Inject

/** Uses Android's protected ACL broadcasts on releases before typed companion events. */
@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
internal class BluetoothLinkReceiver : BroadcastReceiver() {
  @Inject internal lateinit var controller: BluetoothAutomationController
  @Inject internal lateinit var appScope: AppCoroutineScope
  @Inject internal lateinit var dispatchers: AppDispatchers

  override fun onReceive(context: Context, intent: Intent) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) return
    val event = BluetoothLinkEvent.from(intent.action, intent) ?: return
    val manager = context.getSystemService(CompanionDeviceManager::class.java) ?: return
    val associationIds =
        try {
          manager.myAssociations.filter { event.matchesAddress(it.deviceMacAddress) }
              .map { it.id }
        } catch (error: SecurityException) {
          Timber.e(error) { "Could not read Bluetooth associations" }
          return
        }
    if (associationIds.isEmpty()) return
    val application = context.applicationContext as Application
    ObjectGraph.ApplicationScope.retrieve(application).inject(this)
    val pending = goAsync()
    appScope.launch(context = dispatchers.main) {
      try {
        for (id in associationIds) {
          controller.updateLink(id, event.transport, event.connected)
        }
      } catch (error: IOException) {
        Timber.e(error) { "Could not load Bluetooth automation settings" }
        controller.onMonitoringUnavailable()
      } finally {
        pending.finish()
      }
    }
  }
}

internal data class BluetoothLinkEvent(val address: String, val transport: Int, val connected: Boolean) {
  fun matchesAddress(mac: MacAddress?): Boolean = address.equals(mac?.toString(), ignoreCase = true)

  companion object {
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun from(action: String?, intent: Intent): BluetoothLinkEvent? {
      val connected =
          when (action) {
            BluetoothDevice.ACTION_ACL_CONNECTED -> true
            BluetoothDevice.ACTION_ACL_DISCONNECTED -> false
            else -> return null
          }
      val device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
          ?: return null
      val transport = intent.getIntExtra(BluetoothDevice.EXTRA_TRANSPORT, BluetoothDevice.TRANSPORT_AUTO)
      if (transport != BluetoothDevice.TRANSPORT_BREDR && transport != BluetoothDevice.TRANSPORT_LE) {
        return null
      }
      return BluetoothLinkEvent(device.address, transport, connected)
    }
  }
}
