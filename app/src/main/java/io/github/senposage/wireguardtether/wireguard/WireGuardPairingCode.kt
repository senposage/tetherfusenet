package io.github.senposage.wireguardtether.wireguard

import android.os.SystemClock
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class WireGuardPairingCode(
    private val now: () -> Long,
    private val generate: () -> String,
) {
  @Inject constructor() : this(SystemClock::elapsedRealtime, PairingProtocol::issuePin)

  private val lock = Mutex()
  private val current = MutableStateFlow<String?>(null)
  val code = current.asStateFlow()
  private var expiresAt = 0L
  private var attempts = 0

  suspend fun issue() = lock.withLock {
    val pin = generate()
    attempts = 0
    expiresAt = now() + LIFETIME_MS
    current.value = pin
  }

  suspend fun isCurrent(pin: String): Boolean = lock.withLock {
    expireIfNeeded()
    current.value == pin
  }

  suspend fun claim(): String? = lock.withLock {
    expireIfNeeded()
    if (attempts >= MAX_ATTEMPTS) current.value = null
    current.value?.also { attempts++ }
  }

  suspend fun expire() = lock.withLock { expireIfNeeded() }

  suspend fun clear() = lock.withLock { current.value = null }

  private fun expireIfNeeded() {
    if (now() >= expiresAt) current.value = null
  }

  private companion object {
    const val LIFETIME_MS = 5 * 60 * 1000L
    const val MAX_ATTEMPTS = 5
  }
}
