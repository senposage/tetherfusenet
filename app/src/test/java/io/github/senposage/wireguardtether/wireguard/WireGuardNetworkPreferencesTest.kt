package io.github.senposage.wireguardtether.wireguard

import android.app.Application
import android.content.Context
import android.os.Build
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import java.io.File
import kotlin.test.assertEquals
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.TIRAMISU], application = Application::class)
class WireGuardNetworkPreferencesTest {

  @get:Rule val folder = TemporaryFolder()

  @Test
  fun migratesHostAndPeerDetailsAndRemovesOnlyTheSelectedPeer() = runTest {
    val context = RuntimeEnvironment.getApplication()
    context.getSharedPreferences("wireguard-network", Context.MODE_PRIVATE).edit()
        .putString("last_host", "192.168.49.1")
        .putString("companion_name_3", "First device")
        .putString("companion_address_3", "192.168.49.2")
        .putString("companion_name_4", "Second device")
        .commit()
    val preferences =
        DataStoreWireGuardNetworkPreferences(
            PreferenceDataStoreFactory.create(
                migrations = listOf(wireGuardNetworkMigration(context)),
                scope = backgroundScope,
                produceFile = { File(folder.root, "wireguard.preferences_pb") },
            ),
        )

    val initial = preferences.read(listOf(3, 4))
    assertEquals("192.168.49.1", initial.exportHost)
    assertEquals(WireGuardNetworkPreferences.Peer("192.168.49.2", "First device"), initial.peers[3])
    preferences.setPeer(4, null)
    preferences.setExportHost("192.168.49.3")
    val changed = preferences.read(listOf(3, 4))
    assertEquals(initial.peers[3], changed.peers[3])
    assertEquals(WireGuardNetworkPreferences.Peer(null, null), changed.peers[4])
    assertEquals("192.168.49.3", changed.exportHost)
  }
}
