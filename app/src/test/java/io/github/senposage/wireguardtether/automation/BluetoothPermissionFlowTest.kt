package io.github.senposage.wireguardtether.automation

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.setContent
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.app.ActivityOptionsCompat
import io.github.senposage.wireguardtether.ObjectGraph
import io.github.senposage.wireguardtether.R
import io.github.senposage.wireguardtether.TFApp
import io.github.senposage.wireguardtether.settings.SettingsInjector
import kotlin.test.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.UPSIDE_DOWN_CAKE], application = TFApp::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BluetoothPermissionFlowTest {
  @get:Rule val compose = createEmptyComposeRule()

  @Test
  fun addingDeviceRequestsBothNearbyPermissionsAndResumesAfterGrant() {
    Robolectric.buildActivity(ComponentActivity::class.java).use { lifecycle ->
      val activity = lifecycle.setup().get()
      shadowOf(activity.packageManager).setSystemFeature(PackageManager.FEATURE_COMPANION_DEVICE_SETUP, true)
      val app = shadowOf(activity.application)
      val bluetooth = Manifest.permission.BLUETOOTH_CONNECT
      val wifi = Manifest.permission.NEARBY_WIFI_DEVICES
      app.grantPermissions(Manifest.permission.ACCESS_WIFI_STATE, Manifest.permission.CHANGE_WIFI_STATE)
      app.denyPermissions(bluetooth, wifi)

      val injector = SettingsInjector()
      ObjectGraph.ApplicationScope.retrieve(activity).plusMain().create()
          .plusSettings().create().inject(injector)
      val observedRequests = mutableListOf<List<String>>()
      var latestRequestCode = 0
      val registry = object : ActivityResultRegistry() {
        override fun <I, O> onLaunch(
            requestCode: Int,
            contract: ActivityResultContract<I, O>,
            input: I,
            options: ActivityOptionsCompat?,
        ) {
          latestRequestCode = requestCode
          observedRequests.add((input as Array<*>).map { it as String })
        }
      }
      val owner = object : ActivityResultRegistryOwner {
        override val activityResultRegistry = registry
      }
      activity.setContent {
        CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner) {
          MaterialTheme {
            BluetoothAutomationSettings(
                checkNotNull(injector.bluetoothAutomation),
                checkNotNull(injector.sharingPermissions).requiredPermissions,
            )
          }
        }
      }

      val add = activity.getString(R.string.bluetooth_automation_add)
      compose.waitUntil(timeoutMillis = 5_000) {
        compose.onAllNodes(hasText(add) and isEnabled()).fetchSemanticsNodes().isNotEmpty()
      }
      compose.onNodeWithText(add).performClick()
      compose.runOnIdle {
        assertEquals(listOf(listOf(bluetooth, wifi)), observedRequests)
        app.grantPermissions(bluetooth)
        registry.dispatchResult(latestRequestCode, mapOf(bluetooth to true, wifi to false))
      }
      compose.onNodeWithText(activity.getString(R.string.bluetooth_automation_open_permissions))
          .assertIsDisplayed()

      compose.onNodeWithText(add).performClick()
      compose.runOnIdle {
        assertEquals(listOf(listOf(bluetooth, wifi), listOf(wifi)), observedRequests)
        app.grantPermissions(wifi)
        registry.dispatchResult(latestRequestCode, mapOf(wifi to true))
      }
      compose.onNodeWithText(activity.getString(R.string.bluetooth_automation_no_devices))
          .assertIsDisplayed()
    }
  }
}
