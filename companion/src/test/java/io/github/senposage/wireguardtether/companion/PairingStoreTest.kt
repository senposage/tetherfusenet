package io.github.senposage.wireguardtether.companion

import android.app.Application
import android.content.Context
import android.os.Build
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import io.github.senposage.wireguardtether.wireguard.CompanionAddress
import io.github.senposage.wireguardtether.wireguard.PairingProtocol
import java.net.Inet4Address
import java.net.InetAddress
import java.util.Base64
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.rules.TemporaryFolder
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.TIRAMISU], application = Application::class, manifest = Config.NONE)
class PairingStoreTest {
  @get:Rule val folder = TemporaryFolder()

  private val context: Context
    get() = RuntimeEnvironment.getApplication()

  @Test
  fun loadsAnExistingPairingWithTheOriginalAddress() = runTest {
    writePreviousPairing("companion-pairing")
    checkOriginalPairing(store())
  }

  @Test
  fun importsAnEarlierPairingOnceAndDoesNotRestoreItAfterForgetting() = runTest {
    writePreviousPairing("legacy-development-pairing")
    val store = store()
    checkOriginalPairing(store)
    store.forget()
    assertNull(store.load())
    assertEquals(false, store.paired.first())
  }

  @Test
  fun savesTheAssignedAddressAndPhoneName() = runTest {
    writePreviousPairing("companion-pairing")
    val store = store()
    val address = InetAddress.getByAddress(byteArrayOf(10, 0, 0, 1)) as Inet4Address
    val pin = ByteArray(16) { 5 }
    val server = encodedKey(6)
    store.savePairing(WifiHosts.Enrollment(pin, server, address, 260, "Test phone", 65535))

    val reloaded = checkNotNull(store.load())
    assertEquals(260, reloaded.companionSlot)
    assertEquals("10.215.68.4", CompanionAddress.ipv4(reloaded.companionSlot))
    assertEquals("fd84:36ea:6f51::104", CompanionAddress.ipv6(reloaded.companionSlot))
    assertArrayEquals(pin, reloaded.certificatePin)
    assertEquals(server, reloaded.serverKey)
    assertEquals(65535, reloaded.pairingPort)
    assertEquals("Test phone", store.phoneDetails.first().name)
  }

  @Test
  fun refreshesTheDisplayedNameAndAddressForTheCurrentPairing() = runTest {
    writePreviousPairing("companion-pairing")
    val store = store()
    val profile = checkNotNull(store.load())
    store.rememberPhoneDetails(profile, "192.168.49.1", "Test phone")
    store.rememberPhoneDetails(profile, "192.168.49.2")
    assertEquals(
        PairingStore.PhoneDetails("192.168.49.2", "Test phone"),
        store.phoneDetails.first(),
    )
    assertEquals("192.168.49.2", store.load()?.lastAddress)
    checkOriginalPairing(store)

    store.forget()
    store.rememberPhoneDetails(profile, "192.168.49.3", "Test phone")
    assertEquals(PairingStore.PhoneDetails(null, null), store.phoneDetails.first())
  }

  private fun TestScope.store(): PairingStore =
      DataStorePairingStore(
          PreferenceDataStoreFactory.create(
              migrations = listOf(CompanionPairingMigration(context)),
              scope = backgroundScope,
              produceFile = { folder.root.resolve("companion.preferences_pb") },
          ),
      )
  private fun writePreviousPairing(name: String) {
    check(
        context.getSharedPreferences(name, Context.MODE_PRIVATE)
            .edit()
            .putString("private_key", encodedKey(1))
            .putString("public_key", encodedKey(2))
            .putString("server_key", encodedKey(3))
            .putString("certificate_pin", Base64.getEncoder().encodeToString(ByteArray(16) { 4 }))
            .commit(),
    )
  }

  private suspend fun checkOriginalPairing(store: PairingStore) {
    val profile = checkNotNull(store.load())
    assertEquals(CompanionAddress.FIRST_SLOT, profile.companionSlot)
    assertEquals(PairingProtocol.PAIRING_PORT, profile.pairingPort)
    assertEquals(encodedKey(1), profile.keys.privateKey)
    assertEquals(encodedKey(2), profile.keys.publicKey)
    assertEquals(encodedKey(3), profile.serverKey)
    assertArrayEquals(ByteArray(16) { 4 }, profile.certificatePin)
  }

  private fun encodedKey(value: Byte) = Base64.getEncoder().encodeToString(ByteArray(32) { value })
}
