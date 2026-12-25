package net.bestia.zone.socket

import java.net.Inet6Address
import java.net.InetAddress

/** Whom a limit per address counts. */
object ClientNetwork {

  private const val NETWORK_BYTES = 8

  /**
   * The IPv4 address, or the /64 network of an IPv6 one: a provider hands a single customer at least that many
   * addresses, so a limit per address would be none.
   */
  fun of(address: InetAddress): String {
    if (address !is Inet6Address) {
      return address.hostAddress
    }

    return address.address.take(NETWORK_BYTES).joinToString("") { "%02x".format(it) } + "/64"
  }
}
