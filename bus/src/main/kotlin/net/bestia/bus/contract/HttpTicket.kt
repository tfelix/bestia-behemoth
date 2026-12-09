package net.bestia.bus.contract

/**
 * The shape of the HTTP ticket a zone hands its game client: `<account>.<secret>`.
 *
 * The account in front is not proof of anything. It tells the api-server which zone node to ask, and that node
 * compares the whole ticket with the one it minted.
 */
object HttpTicket {

  private const val SEPARATOR = '.'

  fun of(accountId: Long, secret: String): String {
    return "$accountId$SEPARATOR$secret"
  }

  /** The account [ticket] claims to be of, or null when it has none in front. */
  fun claimedAccount(ticket: String): Long? {
    val account = ticket.substringBefore(SEPARATOR, missingDelimiterValue = "")

    return account.toLongOrNull()?.takeIf { it > 0 }
  }
}
