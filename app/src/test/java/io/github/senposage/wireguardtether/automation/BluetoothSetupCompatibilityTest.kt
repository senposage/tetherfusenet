package io.github.senposage.wireguardtether.automation

import android.Manifest
import android.app.Application
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Intent
import android.net.MacAddress
import android.os.Build
import io.github.senposage.wireguardtether.R
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class BluetoothSetupCompatibilityTest {
  private val app: Application
    get() = RuntimeEnvironment.getApplication()

  @Test
  @Config(sdk = [Build.VERSION_CODES.UPSIDE_DOWN_CAKE, Build.VERSION_CODES.VANILLA_ICE_CREAM])
  fun android14And15EnableTheAclReceiverAndPollingButDisableTypedCompanionEvents() {
    assertTrue(app.resources.getBoolean(R.bool.bluetooth_automation_supported))
    assertTrue(app.resources.getBoolean(R.bool.bluetooth_automation_link_events))
    assertFalse(app.resources.getBoolean(R.bool.bluetooth_automation_companion_events))
  }

  @Test
  @Config(sdk = [Build.VERSION_CODES.CINNAMON_BUN])
  fun newerAndroidUsesOnlyTypedCompanionEvents() {
    assertTrue(app.resources.getBoolean(R.bool.bluetooth_automation_supported))
    assertFalse(app.resources.getBoolean(R.bool.bluetooth_automation_link_events))
    assertTrue(app.resources.getBoolean(R.bool.bluetooth_automation_companion_events))
  }

  @Test
  @Config(sdk = [Build.VERSION_CODES.UPSIDE_DOWN_CAKE])
  fun setupRequestsMissingBluetoothAndSharingPermissionsTogether() {
    val bluetooth = Manifest.permission.BLUETOOTH_CONNECT
    val wifi = Manifest.permission.NEARBY_WIFI_DEVICES
    val sharing = listOf(Manifest.permission.ACCESS_WIFI_STATE, Manifest.permission.CHANGE_WIFI_STATE, wifi)
    val shadow = shadowOf(app)
    shadow.grantPermissions(Manifest.permission.ACCESS_WIFI_STATE, Manifest.permission.CHANGE_WIFI_STATE)
    shadow.denyPermissions(bluetooth, wifi)
    assertEquals(listOf(bluetooth, wifi), missingAutomationPermissions(app, sharing))
    shadow.grantPermissions(bluetooth)
    assertEquals(listOf(wifi), missingAutomationPermissions(app, sharing))
    shadow.grantPermissions(wifi)
    assertEquals(emptyList(), missingAutomationPermissions(app, sharing))
  }

  @Test
  @Config(sdk = [Build.VERSION_CODES.CINNAMON_BUN])
  fun setupAlsoRequestsLocalNetworkPermissionOnAndroid17() {
    val local = Manifest.permission.ACCESS_LOCAL_NETWORK
    val shadow = shadowOf(app)
    shadow.grantPermissions(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.NEARBY_WIFI_DEVICES)
    shadow.denyPermissions(local)
    val sharing = listOf(Manifest.permission.NEARBY_WIFI_DEVICES, local)
    assertEquals(listOf(local), missingAutomationPermissions(app, sharing))
    shadow.grantPermissions(local)
    assertEquals(emptyList(), missingAutomationPermissions(app, sharing))
  }

  @Test
  @Config(sdk = [Build.VERSION_CODES.UPSIDE_DOWN_CAKE])
  fun onlyRecognizedAclActionsWithADeviceAndTransportBecomeLinkEvents() {
    val address = "12:34:56:78:9A:BC"
    val adapter = checkNotNull(app.getSystemService(BluetoothManager::class.java)?.adapter)
    val device = adapter.getRemoteDevice(address)
    val connection = Intent(BluetoothDevice.ACTION_ACL_CONNECTED)
        .putExtra(BluetoothDevice.EXTRA_DEVICE, device)
        .putExtra(BluetoothDevice.EXTRA_TRANSPORT, BluetoothDevice.TRANSPORT_BREDR)
    val connected = checkNotNull(BluetoothLinkEvent.from(connection.action, connection))
    assertEquals(
        BluetoothLinkEvent(address, BluetoothDevice.TRANSPORT_BREDR, true),
        connected,
    )
    assertTrue(connected.matchesAddress(MacAddress.fromString("12:34:56:78:9a:bc")))
    assertFalse(connected.matchesAddress(MacAddress.fromString("12:34:56:78:9a:bd")))
    assertFalse(connected.matchesAddress(null))
    val disconnection = Intent(connection).setAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
        .putExtra(BluetoothDevice.EXTRA_TRANSPORT, BluetoothDevice.TRANSPORT_LE)
    assertEquals(
        BluetoothLinkEvent(address, BluetoothDevice.TRANSPORT_LE, false),
        BluetoothLinkEvent.from(disconnection.action, disconnection),
    )
    assertNull(BluetoothLinkEvent.from(BluetoothDevice.ACTION_FOUND, connection))
    assertNull(BluetoothLinkEvent.from(connection.action, Intent(connection).apply { removeExtra(BluetoothDevice.EXTRA_DEVICE) }))
    assertNull(BluetoothLinkEvent.from(connection.action, Intent(connection).apply { removeExtra(BluetoothDevice.EXTRA_TRANSPORT) }))
  }
}
