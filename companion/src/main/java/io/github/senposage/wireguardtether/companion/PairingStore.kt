package io.github.senposage.wireguardtether.companion

import android.content.Context
import androidx.datastore.core.DataMigration
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import io.github.senposage.wireguardtether.wireguard.CompanionAddress
import io.github.senposage.wireguardtether.wireguard.PairingProtocol
import io.github.senposage.wireguardtether.wireguard.WireGuardNative
import java.io.File
import java.io.IOException
import java.util.Base64
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

internal interface PairingStore {
  class Keys(val privateKey: String, val publicKey: String)

  class Profile(
      val keys: Keys,
      val certificatePin: ByteArray,
      val serverKey: String,
      val lastAddress: String?,
      val companionSlot: Int,
      val pairingPort: Int,
  )

  data class PhoneDetails(val address: String? = null, val name: String? = null)

  val paired: Flow<Boolean>
  val phoneDetails: Flow<PhoneDetails>

  suspend fun load(): Profile?
  suspend fun loadOrCreateKeys(): Keys
  suspend fun savePairing(enrollment: WifiHosts.Enrollment)
  suspend fun rememberPhoneDetails(profile: Profile, address: String, name: String? = null)
  suspend fun forget()
}

private const val LEGACY_PREFERENCES = "companion-pairing"
private val PRIVATE = stringPreferencesKey("private_key")
private val PUBLIC = stringPreferencesKey("public_key")
private val PIN = stringPreferencesKey("certificate_pin")
private val SERVER = stringPreferencesKey("server_key")
private val ADDRESS = stringPreferencesKey("last_address")
private val PHONE_NAME = stringPreferencesKey("phone_name")
private val SLOT = intPreferencesKey("companion_slot")
private val PAIRING_PORT = intPreferencesKey("pairing_port")
private val MIGRATED = booleanPreferencesKey("pairing_migrated")

@Singleton
internal class DataStorePairingStore
@Inject
constructor(private val store: DataStore<Preferences>) : PairingStore {
  override val paired =
      store.data.map { data ->
        data[PRIVATE] != null && data[PUBLIC] != null && data[PIN] != null && data[SERVER] != null
      }.distinctUntilChanged()

  override val phoneDetails =
      store.data.map { PairingStore.PhoneDetails(it[ADDRESS], it[PHONE_NAME]) }.distinctUntilChanged()

  override suspend fun load(): PairingStore.Profile? {
    val values = store.data.first()
    val keys = values.keys() ?: return null
    val pin = values[PIN] ?: return null
    val serverKey = values[SERVER] ?: return null
    return PairingStore.Profile(
        keys,
        Base64.getDecoder().decode(pin),
        serverKey,
        values[ADDRESS],
        values[SLOT] ?: CompanionAddress.FIRST_SLOT,
        values[PAIRING_PORT] ?: PairingProtocol.PAIRING_PORT,
    )
  }

  override suspend fun loadOrCreateKeys(): PairingStore.Keys {
    val stored = store.edit { values ->
      if (values.keys() == null) {
        val pair =
            WireGuardNative.generateKeyPair()?.split('\n')
                ?: throw IOException("Could not generate WireGuard keys")
        values[PRIVATE] = pair[0]
        values[PUBLIC] = pair[1]
      }
    }
    return checkNotNull(stored.keys())
  }

  override suspend fun savePairing(enrollment: WifiHosts.Enrollment) {
    store.edit { values ->
      values[PIN] = Base64.getEncoder().encodeToString(enrollment.certificate)
      values[SERVER] = enrollment.serverKey
      enrollment.address.hostAddress?.let { values[ADDRESS] = it }
      values[SLOT] = enrollment.companionSlot
      values[PAIRING_PORT] = enrollment.pairingPort
      val name = enrollment.phoneName
      if (name == null) values.remove(PHONE_NAME) else values[PHONE_NAME] = name
    }
  }

  override suspend fun rememberPhoneDetails(
      profile: PairingStore.Profile,
      address: String,
      name: String?,
  ) {
    store.edit { values ->
      if (values[SERVER] == profile.serverKey && values[PUBLIC] == profile.keys.publicKey) {
        values[ADDRESS] = address
        name?.let { values[PHONE_NAME] = it }
      }
    }
  }

  override suspend fun forget() {
    store.edit { values ->
      values.clear()
      values[MIGRATED] = true
    }
  }

  private fun Preferences.keys(): PairingStore.Keys? {
    val privateKey = this[PRIVATE] ?: return null
    val publicKey = this[PUBLIC] ?: return null
    return PairingStore.Keys(privateKey, publicKey)
  }
}

internal class CompanionPairingMigration(private val context: Context) : DataMigration<Preferences> {
  override suspend fun shouldMigrate(currentData: Preferences): Boolean = currentData[MIGRATED] != true

  override suspend fun migrate(currentData: Preferences): Preferences {
    val legacy = legacyValues()
    return currentData.toMutablePreferences().apply {
      for (key in listOf(PRIVATE, PUBLIC, PIN, SERVER, ADDRESS, PHONE_NAME)) {
        val value = legacy[key.name] as? String
        if (this[key] == null && value != null) this[key] = value
      }
      val slot = legacy[SLOT.name] as? Int
      if (this[SLOT] == null && slot != null && CompanionAddress.isValid(slot)) this[SLOT] = slot
      this[MIGRATED] = true
    }
  }

  override suspend fun cleanUp() = Unit

  private fun legacyValues(): Map<String, *> {
    val primary = context.getSharedPreferences(LEGACY_PREFERENCES, Context.MODE_PRIVATE).all
    val directory = File(context.dataDir, "shared_prefs")
    if (
        primary.isNotEmpty() ||
            File(directory, "$LEGACY_PREFERENCES.xml").exists() ||
            File(directory, "$LEGACY_PREFERENCES.xml.bak").exists()
    ) {
      return primary
    }

    // Early previews used a different preference file. Recognize only the original pairing record.
    return directory.listFiles().orEmpty().asSequence()
        .filter { it.isFile && it.extension == "xml" }
        .map { context.getSharedPreferences(it.nameWithoutExtension, Context.MODE_PRIVATE).all }
        .filter(::isEarlyPairing)
        .toList()
        .singleOrNull().orEmpty()
  }

  private fun isEarlyPairing(values: Map<String, *>): Boolean {
    val required = setOf(PRIVATE.name, PUBLIC.name, SERVER.name, PIN.name)
    if (values.keys - ADDRESS.name != required || values.values.any { it !is String }) return false
    return try {
      val decoder = Base64.getDecoder()
      required.all { key ->
        val size = if (key == PIN.name) 16 else 32
        decoder.decode(values.getValue(key) as String).size == size
      }
    } catch (_: IllegalArgumentException) {
      false
    }
  }
}
