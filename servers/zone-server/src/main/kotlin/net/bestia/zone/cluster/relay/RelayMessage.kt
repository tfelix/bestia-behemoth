package net.bestia.zone.cluster.relay

import net.bestia.account.Authority

/** What a player's gateway node and sim node tell each other about the player's connection. */
sealed interface RelayMessage {

  /**
   * Envelopes for clients of the gateway, each to every account in [accountIds] and in this order.
   *
   * @property skipBusy see [net.bestia.zone.message.ClientSockets.writeEncoded]
   */
  class ToClients(val accountIds: LongArray, val envelopes: List<ByteArray>, val skipBusy: Boolean) : RelayMessage

  /** The sim node ends a client's connection. */
  class Close(val accountId: Long, val reason: String) : RelayMessage

  /**
   * A client authenticated on the gateway.
   *
   * @property httpTicket what the gateway gave the client for the web API, which asks the sim node
   */
  class Connected(val accountId: Long, val authorities: Set<Authority>, val httpTicket: String) : RelayMessage

  /** An envelope a client sent, as it came off the socket. */
  class FromClient(val accountId: Long, val envelope: ByteArray) : RelayMessage

  class Disconnected(val accountId: Long) : RelayMessage
}
