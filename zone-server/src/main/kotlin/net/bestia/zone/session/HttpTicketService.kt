package net.bestia.zone.session

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.bus.contract.HttpTicket
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Service
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import org.springframework.core.annotation.Order

/**
 * The credential the client's HTTP requests carry, minted per socket session.
 *
 * The requests go to the api-server, which asks the zone over the bus whose ticket it is. Named for what it
 * authenticates rather than for its one current use, the map: nothing about a session credential is map-shaped.
 *
 * ### Why not the login token
 *
 * That was the first answer and it was wrong in a way worth recording, because the mistake is inviting: the
 * client already holds a signed token, so reusing it looks free. But a login token expires - an hour after
 * it was issued, in this deployment - while a session does not, and the socket only judges it once at the
 * handshake. So an hour into play the game carried on working perfectly and *every* map request started
 * coming back 401, with the client having no way to tell an expired token from a forged one.
 *
 * A ticket has no expiry of its own because it does not need one: it is forgotten when the connection that
 * owns it goes away, which is the only lifetime an HTTP caller ever wanted. That it is opaque rather than
 * signed is the same reasoning - there is nothing to verify when the store *is* the authority.
 *
 * In a cluster the store is on the node that holds the connection, so a ticket starts with its account: that is
 * what lets the api-server find this node. See [HttpTicket].
 *
 * The ticket names an *account*, never a master. A request names its master, and the zone checks the master is
 * that account's, so editing a request reaches no character but the player's own.
 *
 * ### Its own store rather than a field on the session
 *
 * This is read from the bus's worker threads and written from Netty's event loops and the IO lane, with no world-thread
 * convention to lean on - so it holds its own concurrent maps. `ConnectionInfoService` also never removes
 * its entries, and a credential has to actually go away when the connection does.
 */
@Service
class HttpTicketService {

  private val byAccount = ConcurrentHashMap<Long, String>()
  private val byTicket = ConcurrentHashMap<String, Long>()

  /**
   * This account's ticket, minting one if it has none.
   *
   * Mint-or-return rather than always-mint so the handshake can put the ticket on the reply *before*
   * flushing it, and the [AccountConnectedEvent] that follows is then a no-op rather than a second ticket
   * that invalidates the one the client was just handed.
   */
  fun ticketFor(accountId: Long): String {
    return byAccount.computeIfAbsent(accountId) {
      val newTicket = HttpTicket.of(accountId, secret = UUID.randomUUID().toString())
      byTicket[newTicket] = accountId
      LOG.debug { "Minted an HTTP ticket for account $accountId" }

      newTicket
    }
  }

  /** The account holding [ticket], or null if no live session presented it. */
  /** Takes the ticket another node gave [accountId]'s client, so the web API finds the account on this node. */
  fun adopt(accountId: Long, ticket: String) {
    byAccount.put(accountId, ticket)?.let { byTicket.remove(it) }
    byTicket[ticket] = accountId
  }

  fun forget(accountId: Long) {
    byAccount.remove(accountId)?.let { byTicket.remove(it) }
  }

  fun accountFor(ticket: String): Long? {
    return byTicket[ticket]
  }

  /**
   * Drops the connection's ticket.
   *
   * Eagerly, for the reason [net.bestia.zone.world.stream.WorldInfoSender] drops its streaming state
   * eagerly: a reconnect must not be able to inherit the old connection's credential.
   */
  @EventListener
  @Order(AccountDisconnectedEvent.ListenerOrder.HTTP_TICKETS)
  fun handleAccountDisconnected(event: AccountDisconnectedEvent) {
    forget(event.accountId)
  }

  /**
   * Covers the paths that never run the socket handshake - the test doubles, and any future gateway that
   * announces a connection rather than accepting one itself. Not redundant with the handshake's own mint,
   * which is why [ticketFor] is mint-or-return.
   */
  @EventListener
  @Order(AccountConnectedEvent.ListenerOrder.HTTP_TICKETS)
  fun handleAccountConnected(event: AccountConnectedEvent) {
    ticketFor(event.accountId)
  }

  private companion object {
    private val LOG = KotlinLogging.logger { }
  }
}
