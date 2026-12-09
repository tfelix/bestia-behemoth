package net.bestia.zone.session

import net.bestia.account.Authority
import net.bestia.bnet.proto.EnvelopeProto.Envelope
import net.bestia.zone.util.AccountId

/**
 * Where everything a client connection does enters the game: it connected, it sent a message, it is gone.
 *
 * The socket knows nothing behind this. So the game an account plays in can run on another node than the one its
 * socket is on, and a node can take in what another node's socket received.
 */
interface ClientInbound {

  fun connected(accountId: AccountId, authorities: Set<Authority>)

  /** A message of an authenticated connection. Called on the connection's event loop, in the order received. */
  fun received(accountId: AccountId, envelope: Envelope)

  fun disconnected(accountId: AccountId)
}
