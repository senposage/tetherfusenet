package com.pyamsoft.tetherfi.companion

import android.content.Context
import android.content.SharedPreferences
import com.pyamsoft.tetherfi.wireguard.CompanionAddress
import com.pyamsoft.tetherfi.wireguard.WireGuardNative
import java.io.File
import java.io.IOException
import java.util.Base64
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

internal class PairingStore(context: Context) {
  private val preferences by lazy {
    synchronized(PREFERENCES_LOCK) {
      val current = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
      restoreLegacyPairing(context, current)
      current
    }
  }

  private fun restoreLegacyPairing(context: Context, current: SharedPreferences) {
    val directory = File(context.dataDir, "shared_prefs")
    val currentFile = File(directory, "$PREFERENCES.xml")
    val currentBackup = File(directory, "$PREFERENCES.xml.bak")
    // An empty current store can be the result of Forget phone.
    if (current.all.isNotEmpty() || currentFile.exists() || currentBackup.exists()) return

    // Earlier builds used a different preference name in this app's private directory.
    val legacy =
        directory.listFiles().orEmpty().asSequence()
            .filter { it.isFile && it.extension == "xml" && it.name != currentFile.name }
            .map { context.getSharedPreferences(it.nameWithoutExtension, Context.MODE_PRIVATE).all }
            .filter(::isLegacyPairing)
            .toList()
            .singleOrNull() ?: return
    val editor = current.edit()
    legacy.forEach { (key, value) -> editor.putString(key, value as String) }
    editor.apply()
  }

  private fun isLegacyPairing(values: Map<String, *>): Boolean {
    val required = setOf(PRIVATE, PUBLIC, SERVER, PIN)
    if (values.keys - ADDRESS != required || values.values.any { it !is String }) return false
    return try {
      val decoder = Base64.getDecoder()
      required.all { key ->
        val expectedSize = if (key == PIN) 16 else 32
        decoder.decode(values.getValue(key) as String).size == expectedSize
      }
    } catch (_: IllegalArgumentException) {
      false
    }
  }

  class Keys(val privateKey: String, val publicKey: String)

  class Profile(
      val keys: Keys,
      val certificatePin: ByteArray,
      val serverKey: String,
      val lastAddress: String?,
      val companionSlot: Int,
  )

  fun load(): Profile? {
    val keys = loadKeys() ?: return null
    val pin = preferences.getString(PIN, null) ?: return null
    val serverKey = preferences.getString(SERVER, null) ?: return null
    return Profile(
        keys,
        Base64.getDecoder().decode(pin),
        serverKey,
        preferences.getString(ADDRESS, null),
        preferences.getInt(SLOT, CompanionAddress.FIRST_SLOT),
    )
  }

  data class PhoneDetails(val address: String?, val name: String?)

  fun phoneDetails() =
      PhoneDetails(preferences.getString(ADDRESS, null), preferences.getString(PHONE_NAME, null))

  fun observePhoneDetails() =
      callbackFlow {
            val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
              if (key == ADDRESS || key == PHONE_NAME || key == null) trySend(phoneDetails())
            }
            preferences.registerOnSharedPreferenceChangeListener(listener)
            trySend(phoneDetails())
            awaitClose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
          }
          .distinctUntilChanged()

  fun rememberPhoneDetails(profile: Profile, address: String, name: String? = null) =
      synchronized(PREFERENCES_LOCK) {
        if (
            preferences.getString(SERVER, null) != profile.serverKey ||
                preferences.getString(PUBLIC, null) != profile.keys.publicKey
        ) {
          return@synchronized
        }
        val current = phoneDetails()
        val updated = PhoneDetails(address, name ?: current.name)
        if (current != updated) {
          preferences.edit().putString(ADDRESS, updated.address).putString(PHONE_NAME, updated.name).apply()
        }
      }

  fun loadOrCreateKeys(): Keys {
    loadKeys()?.let {
      return it
    }
    val pair =
        WireGuardNative.generateKeyPair()?.split('\n')
            ?: throw IOException("Could not generate WireGuard keys")
    val keys = Keys(pair[0], pair[1])
    if (
        !preferences
            .edit()
            .putString(PRIVATE, keys.privateKey)
            .putString(PUBLIC, keys.publicKey)
            .commit()
    ) {
      throw IOException("Could not save WireGuard keys")
    }
    return keys
  }

  private fun loadKeys(): Keys? {
    val privateKey = preferences.getString(PRIVATE, null) ?: return null
    val publicKey = preferences.getString(PUBLIC, null) ?: return null
    return Keys(privateKey, publicKey)
  }

  fun savePairing(enrollment: WifiHosts.Enrollment) = synchronized(PREFERENCES_LOCK) {
    if (
        !preferences
            .edit()
            .putString(PIN, Base64.getEncoder().encodeToString(enrollment.certificate))
            .putString(SERVER, enrollment.serverKey)
            .putString(ADDRESS, enrollment.address.hostAddress)
            .putString(PHONE_NAME, enrollment.phoneName)
            .putInt(SLOT, enrollment.companionSlot)
            .commit()
    ) {
      throw IOException("Could not save the phone pairing")
    }
  }

  fun forget() = synchronized(PREFERENCES_LOCK) {
    if (!preferences.edit().clear().commit()) throw IOException("Could not remove the pairing")
  }

  private companion object {
    val PREFERENCES_LOCK = Any()
    const val PREFERENCES = "companion-pairing"
    const val PRIVATE = "private_key"
    const val PUBLIC = "public_key"
    const val PIN = "certificate_pin"
    const val SERVER = "server_key"
    const val ADDRESS = "last_address"
    const val PHONE_NAME = "phone_name"
    const val SLOT = "companion_slot"
  }
}
