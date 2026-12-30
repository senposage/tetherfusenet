package io.github.senposage.wireguardtether.companion

import android.app.Application
import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStore
import dagger.Binds
import dagger.BindsInstance
import dagger.Component
import dagger.Module
import dagger.Provides
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

internal class CompanionApp : Application() {
  val component by lazy { DaggerCompanionComponent.factory().create(this) }
}

internal data class CompanionDispatchers(val main: CoroutineDispatcher, val io: CoroutineDispatcher)

private val Context.pairingDataStore by
    preferencesDataStore(
        name = "companion-vpn",
        produceMigrations = { listOf(CompanionPairingMigration(it.applicationContext)) },
    )

@Singleton
@Component(modules = [CompanionComponent.Provider::class])
internal interface CompanionComponent {
  fun inject(activity: CompanionActivity)
  fun inject(receiver: BootReceiver)
  fun inject(service: CompanionVpnService)

  @Component.Factory
  interface Factory {
    fun create(@BindsInstance application: Application): CompanionComponent
  }

  @Module
  abstract class Provider {
    @Binds
    abstract fun bindPairingStore(store: DataStorePairingStore): PairingStore

    companion object {
      @Provides
      fun provideContext(application: Application): Context = application

      @Provides
      @Singleton
      fun providePairingDataStore(context: Context): DataStore<Preferences> = context.pairingDataStore

      @Provides
      @Singleton
      fun provideDispatchers(): CompanionDispatchers =
          CompanionDispatchers(main = Dispatchers.Main.immediate, io = Dispatchers.IO)
    }
  }
}
