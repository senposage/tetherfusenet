package io.github.senposage.wireguardtether.wireguard

import java.io.IOException

internal data class CompanionPeer(val slot: Int, val publicKey: String, val number: Int)

internal class CompanionPeers
private constructor(val peers: List<CompanionPeer>, val nextSlot: Int) {
  fun add(publicKey: String): CompanionPeers {
    check(CompanionAddress.isValid(nextSlot) && peers.none { it.publicKey == publicKey })
    val usedNumbers = peers.map(CompanionPeer::number).toSet()
    val number = (1..(peers.size + 1)).first { it !in usedNumbers }
    // Reuse the display number without routing a new peer to an old peer's address.
    return CompanionPeers(peers + CompanionPeer(nextSlot, publicKey, number), nextSlot + 1)
  }

  fun remove(peer: CompanionPeer): CompanionPeers = CompanionPeers(peers - peer, nextSlot)

  fun encode(): List<String> =
      listOf("$FORMAT$nextSlot") + peers.map { "${it.slot}:${it.number}:${it.publicKey}" }

  companion object {
    private const val ADDRESS_ONLY_FORMAT = "companions-v2:"
    private const val FORMAT = "companions-v3:"
    val EMPTY = CompanionPeers(emptyList(), CompanionAddress.FIRST_SLOT)

    fun decode(fields: List<String>): CompanionPeers {
      val header = fields.firstOrNull() ?: return EMPTY
      val format =
          when {
            header.startsWith(FORMAT) -> FORMAT
            header.startsWith(ADDRESS_ONLY_FORMAT) -> ADDRESS_ONLY_FORMAT
            else -> {
              if (fields.size != 1) throw invalidProfile()
              // The original file stored only a public key, with an implicit address slot.
              return if (header.isEmpty()) EMPTY else EMPTY.add(header)
            }
          }

      val nextSlot = header.removePrefix(format).toIntOrNull() ?: throw invalidProfile()
      if (nextSlot !in CompanionAddress.FIRST_SLOT..(CompanionAddress.LAST_SLOT + 1)) {
        throw invalidProfile()
      }
      val usedSlots = mutableSetOf<Int>()
      val usedKeys = mutableSetOf<String>()
      val usedNumbers = mutableSetOf<Int>()
      val peers =
          fields.drop(1).map { line ->
            val slot = line.substringBefore(':').toIntOrNull() ?: throw invalidProfile()
            val rest = line.substringAfter(':', "")
            val number =
                if (format == FORMAT) rest.substringBefore(':').toIntOrNull() ?: throw invalidProfile()
                else CompanionAddress.number(slot)
            val key = if (format == FORMAT) rest.substringAfter(':', "") else rest
            if (
                !CompanionAddress.isValid(slot) ||
                    slot >= nextSlot ||
                    key.isBlank() ||
                    number !in 1..CompanionAddress.number(CompanionAddress.LAST_SLOT) ||
                    !usedNumbers.add(number) ||
                    !usedSlots.add(slot) ||
                    !usedKeys.add(key)
            ) {
              throw invalidProfile()
            }
            CompanionPeer(slot, key, number)
          }
      return CompanionPeers(peers, nextSlot)
    }

    private fun invalidProfile() = IOException("Could not read the paired companions")
  }
}
