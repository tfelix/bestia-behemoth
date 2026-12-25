package net.bestia.login.ratelimit

import jakarta.servlet.http.HttpServletRequest
import java.net.Inet6Address
import java.net.InetAddress

/** Whom a limit per address counts. */
object ClientNetwork {

  private const val NETWORK_BYTES = 8

  /**
   * The caller's IPv4 address, or the /64 network of an IPv6 one: a provider hands a single customer at least that
   * many addresses, so a limit per address would be none.
   */
  fun of(request: HttpServletRequest): String {
    return of(request.remoteAddr)
  }

  fun of(remoteAddress: String): String {
    if (':' !in remoteAddress) {
      return remoteAddress
    }

    val address = InetAddress.getByName(remoteAddress.substringBefore('%'))
    if (address !is Inet6Address) {
      return address.hostAddress
    }

    return address.address.take(NETWORK_BYTES).joinToString("") { "%02x".format(it) } + "/64"
  }
}
