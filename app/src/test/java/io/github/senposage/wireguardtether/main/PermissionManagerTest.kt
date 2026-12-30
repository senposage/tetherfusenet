package io.github.senposage.wireguardtether.main

import android.Manifest
import android.os.Build
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import io.github.senposage.wireguardtether.ObjectGraph
import io.github.senposage.wireguardtether.TFApp
import io.github.senposage.wireguardtether.status.PermissionRequests
import kotlin.test.assertTrue
import kotlinx.coroutines.launch
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.UPSIDE_DOWN_CAKE], application = TFApp::class)
class PermissionManagerTest {
  @Test
  fun manualSharingPermissionRequestReachesTheAndroidPermissionLauncher() {
    Robolectric.buildActivity(ComponentActivity::class.java).use { lifecycle ->
      val activity = lifecycle.get()
      val request = Manifest.permission.NEARBY_WIFI_DEVICES
      shadowOf(activity.application).denyPermissions(request)
      val component = ObjectGraph.ApplicationScope.retrieve(activity).plusMain().create()
      val injector = MainInjector()
      component.inject(injector)
      PermissionManager.createAndRegister(activity, component)
      lifecycle.setup()
      val mainLooper = shadowOf(Looper.getMainLooper())
      mainLooper.idle()

      activity.lifecycleScope.launch {
        checkNotNull(injector.permissionRequestBus).emit(PermissionRequests.Server)
      }
      mainLooper.idle()
      val requested = checkNotNull(shadowOf(activity).lastRequestedPermission)
      assertTrue(request in requested.requestedPermissions)
    }
  }
}
