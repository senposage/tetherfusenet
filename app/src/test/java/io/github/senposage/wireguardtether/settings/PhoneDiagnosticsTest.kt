package io.github.senposage.wireguardtether.settings

import android.app.Activity
import android.app.AlertDialog
import android.app.Application
import android.content.ClipboardManager
import android.content.Intent
import android.os.Looper
import io.github.senposage.wireguardtether.BuildConfig
import io.github.senposage.wireguardtether.R
import io.github.senposage.wireguardtether.automation.BluetoothAutomationConfig
import io.github.senposage.wireguardtether.automation.BluetoothAutomationController
import io.github.senposage.wireguardtether.server.status.RunningStatus
import io.github.senposage.wireguardtether.service.prereq.HotspotStartBlocker
import io.github.senposage.wireguardtether.tile.ProxyTileAction
import io.github.senposage.wireguardtether.tile.TileActionResolver
import io.github.senposage.wireguardtether.wireguard.ReleaseDiagnostics
import io.github.senposage.wireguardtether.wireguard.showReleaseDiagnostics
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlertDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class PhoneDiagnosticsTest {
  @Test
  fun reportUsesSafeStateAndOmitsRawErrorsAndAssociationIds() {
    val report =
        phoneDiagnostics(
            version = "1.0.0",
            sdk = 37,
            config = BluetoothAutomationConfig(associationIds = setOf(98765)),
            sharing = RunningStatus.HotspotError(IllegalStateException("private endpoint")),
            wireGuardEnabled = true,
            event = BluetoothAutomationController.ObservedBluetoothEvent(ReleaseDiagnostics.BluetoothEvent.CONNECTED, 1000),
            lastPacketMillis = 2000,
            blockers = HotspotStartBlocker.entries,
        )
    assertEquals(ReleaseDiagnostics.Sharing.ERROR, report.sharing)
    assertEquals(ReleaseDiagnostics.BluetoothMode.SYSTEM_EVENTS, report.bluetoothMode)
    assertEquals(ReleaseDiagnostics.BluetoothEvent.CONNECTED, report.lastBluetoothEvent)
    assertEquals(ReleaseDiagnostics.StartBlocker.entries.toSet(), report.startBlockers)
    assertFalse(report.render().contains("private endpoint"))
    assertFalse(report.render().contains("98765"))
  }

  @Test
  fun reportDistinguishesUnsupportedMonitoringAndNoSelections() {
    fun mode(config: BluetoothAutomationConfig?) =
        phoneDiagnostics("1.0.0", 33, config, RunningStatus.NotRunning, false, null, null, emptyList())
            .bluetoothMode
    assertEquals(ReleaseDiagnostics.BluetoothMode.UNAVAILABLE, mode(null))
    assertEquals(ReleaseDiagnostics.BluetoothMode.OFF, mode(BluetoothAutomationConfig()))
    assertEquals(
        ReleaseDiagnostics.BluetoothMode.POLLING,
        mode(BluetoothAutomationConfig(setOf(1), 30, systemEventsOnly = false)),
    )
  }

  @Test
  fun diagnosticsAreCopiedOnlyAfterTappingCopy() {
    Robolectric.buildActivity(Activity::class.java).use { controller ->
      val activity = controller.setup().get()
      val clipboard = checkNotNull(activity.getSystemService(ClipboardManager::class.java))
      val report = "Wire Guard Tether diagnostics (phone)\nSharing: STOPPED"
      showReleaseDiagnostics(activity, report)

      assertFalse(clipboard.hasPrimaryClip())
      ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
      shadowOf(Looper.getMainLooper()).idle()
      assertEquals(report, clipboard.primaryClip?.getItemAt(0)?.text?.toString())
    }
  }

  @Test
  fun shortcutsUseTheInstalledPackageAndForkActions() {
    Robolectric.buildActivity(Activity::class.java).use { controller ->
      val activity = controller.setup().get()
      assertEquals(BuildConfig.APPLICATION_ID, activity.getString(R.string.shortcut_target_package))
      assertEquals(
          ProxyTileAction.START,
          TileActionResolver.getTileAction(Intent("io.github.senposage.wireguardtether.action.START"), ProxyTileAction.TOGGLE),
      )
      assertEquals(
          ProxyTileAction.STOP,
          TileActionResolver.getTileAction(Intent("io.github.senposage.wireguardtether.action.STOP"), ProxyTileAction.TOGGLE),
      )
    }
  }
}
