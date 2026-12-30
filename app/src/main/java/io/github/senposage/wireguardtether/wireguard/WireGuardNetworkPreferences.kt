package io.github.senposage.wireguardtether.wireguard

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.SharedPreferencesMigration
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first

internal interface WireGuardNetworkPreferences {
  data class Peer(val address: String?, val name: String?)
  data class Snapshot(val exportHost: String?, val peers: Map<Int, Peer>)

  suspend fun read(slots: Collection<Int>): Snapshot

  suspend fun setExportHost(address: String)

  suspend fun setPeer(slot: Int, peer: Peer?)
}

internal fun wireGuardNetworkMigration(context: Context) =
    SharedPreferencesMigration(context, "wireguard-network")

@Singleton
internal class DataStoreWireGuardNetworkPreferences
@Inject
constructor(private val store: DataStore<Preferences>) : WireGuardNetworkPreferences {

  override suspend fun read(slots: Collection<Int>): WireGuardNetworkPreferences.Snapshot {
    val values = store.data.first()
    val peers =
        slots.associateWith { slot ->
          WireGuardNetworkPreferences.Peer(values[addressKey(slot)], values[nameKey(slot)])
        }
    return WireGuardNetworkPreferences.Snapshot(values[LAST_HOST], peers)
  }

  override suspend fun setExportHost(address: String) {
    store.edit { it[LAST_HOST] = address }
  }

  override suspend fun setPeer(slot: Int, peer: WireGuardNetworkPreferences.Peer?) {
    store.edit { values ->
      fun update(key: Preferences.Key<String>, value: String?) {
        if (value == null) values.remove(key) else values[key] = value
      }

      update(addressKey(slot), peer?.address)
      update(nameKey(slot), peer?.name)
    }
  }

  private companion object {
    val LAST_HOST = stringPreferencesKey("last_host")
    fun addressKey(slot: Int) = stringPreferencesKey("companion_address_$slot")
    fun nameKey(slot: Int) = stringPreferencesKey("companion_name_$slot")
  }
}
