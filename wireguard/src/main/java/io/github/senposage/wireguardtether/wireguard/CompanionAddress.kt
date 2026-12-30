package io.github.senposage.wireguardtether.wireguard

object CompanionAddress {
  const val FIRST_SLOT = 3
  const val LAST_SLOT = 65535

  fun isValid(slot: Int): Boolean = slot in FIRST_SLOT..LAST_SLOT

  fun number(slot: Int): Int = slot - FIRST_SLOT + 1

  fun ipv4(slot: Int): String {
    // Keep the original companion at 10.215.67.3 and skip the standard peer's address.
    val suffix = (67 * 256 + slot) and 0xffff
    return "10.215.${suffix / 256}.${suffix % 256}"
  }

  fun ipv6(slot: Int): String = "fd84:36ea:6f51::${slot.toString(16)}"
}
