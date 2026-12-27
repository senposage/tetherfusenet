package com.pyamsoft.tetherfi.wireguard

import java.io.IOException

internal data class CompanionPeer(val slot: Int, val publicKey: String)

internal class CompanionPeers
private constructor(val peers: List<CompanionPeer>, val nextSlot: Int) {
  fun add(publicKey: String): CompanionPeers {
    check(CompanionAddress.isValid(nextSlot) && peers.none { it.publicKey == publicKey })
    return CompanionPeers(peers + CompanionPeer(nextSlot, publicKey), nextSlot + 1)
  }

  fun remove(peer: CompanionPeer): CompanionPeers = CompanionPeers(peers - peer, nextSlot)

  fun encode(): List<String> =
      listOf("$FORMAT$nextSlot") + peers.map { "${it.slot}:${it.publicKey}" }

  companion object {
    private const val FORMAT = "companions-v2:"
    val EMPTY = CompanionPeers(emptyList(), CompanionAddress.FIRST_SLOT)

    fun decode(fields: List<String>): CompanionPeers {
      val header = fields.firstOrNull() ?: return EMPTY
      if (!header.startsWith(FORMAT)) {
        if (fields.size != 1) throw invalidProfile()
        // The original file stored only a public key, with an implicit address slot.
        return if (header.isEmpty()) EMPTY else EMPTY.add(header)
      }

      val nextSlot = header.removePrefix(FORMAT).toIntOrNull() ?: throw invalidProfile()
      if (nextSlot !in CompanionAddress.FIRST_SLOT..(CompanionAddress.LAST_SLOT + 1)) {
        throw invalidProfile()
      }
      val usedSlots = mutableSetOf<Int>()
      val usedKeys = mutableSetOf<String>()
      val peers =
          fields.drop(1).map { line ->
            val slot = line.substringBefore(':').toIntOrNull() ?: throw invalidProfile()
            val key = line.substringAfter(':', "")
            if (
                !CompanionAddress.isValid(slot) ||
                    slot >= nextSlot ||
                    key.isBlank() ||
                    !usedSlots.add(slot) ||
                    !usedKeys.add(key)
            ) {
              throw invalidProfile()
            }
            CompanionPeer(slot, key)
          }
      return CompanionPeers(peers, nextSlot)
    }

    private fun invalidProfile() = IOException("Could not read the paired companions")
  }
}
