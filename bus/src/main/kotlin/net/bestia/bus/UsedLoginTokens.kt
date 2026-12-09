package net.bestia.bus

/** The login tokens already used on any zone node, so a token sniffed on one node cannot log in on another. */
fun interface UsedLoginTokens {

  /**
   * Marks [tokenId] as used for [ttlSeconds], which should outlast the token.
   *
   * @return false when it was used before
   */
  fun claim(tokenId: String, ttlSeconds: Long): Boolean
}
