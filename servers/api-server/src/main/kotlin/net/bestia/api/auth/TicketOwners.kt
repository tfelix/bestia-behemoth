package net.bestia.api.auth

import com.github.benmanes.caffeine.cache.Cache
import com.github.benmanes.caffeine.cache.Caffeine
import io.micrometer.core.instrument.MeterRegistry
import io.micrometer.core.instrument.binder.cache.CaffeineCacheMetrics
import net.bestia.api.bus.ZoneClient
import net.bestia.api.metrics.AuthMetrics
import net.bestia.bus.contract.BusReply
import net.bestia.bus.contract.HttpTicket
import net.bestia.bus.contract.ZoneAnswer
import net.bestia.bus.contract.ZoneQuery
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Component
import org.springframework.web.server.ResponseStatusException
import java.time.Duration

/**
 * Whose game connection a ticket belongs to, asked of the zone and remembered briefly. A ticket dies with its
 * socket; the account's `Presence` event drops it here at once, and the TTL bounds how long a missed event can
 * keep a dead ticket working.
 */
@Component
class TicketOwners(
  private val zone: ZoneClient,
  private val metrics: AuthMetrics,
  registry: MeterRegistry,
) {

  private val owners: Cache<String, Long> = Caffeine.newBuilder()
    .expireAfterWrite(TIME_TO_LIVE)
    .maximumSize(MAX_TICKETS)
    .recordStats()
    .build<String, Long>()
    .also { CaffeineCacheMetrics.monitor(registry, it, "ticket_owners") }

  /**
   * The ticket's account, or null when no live connection holds it.
   *
   * @throws ResponseStatusException when the zone is too busy to say: a refused ticket makes the game client give up
   *   on the map until its next login.
   */
  fun accountFor(ticket: String): Long? {
    owners.getIfPresent(ticket)?.let {
      metrics.ticketLookup(AuthMetrics.TicketLookup.CACHE_HIT)
      return it
    }

    // The claimed account only picks the node to ask. That node holds the ticket and decides whose it is.
    val reply = zone.ask(HttpTicket.claimedAccount(ticket) ?: NO_ACCOUNT_CLAIMED, ZoneQuery.WhoseTicket(ticket))
    if (reply.status == BusReply.Status.BUSY) {
      throw ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "The zone is busy")
    }

    val owner = (reply.answer as? ZoneAnswer.TicketOwner)?.takeIf { reply.status == BusReply.Status.OK }
    if (owner == null) {
      metrics.ticketLookup(AuthMetrics.TicketLookup.ZONE_MISS)
      return null
    }

    metrics.ticketLookup(AuthMetrics.TicketLookup.ZONE_HIT)
    owners.put(ticket, owner.accountId)
    return owner.accountId
  }

  fun forgetAccount(accountId: Long) {
    owners.asMap().values.removeIf { it == accountId }
  }

  private companion object {
    val TIME_TO_LIVE: Duration = Duration.ofSeconds(30)
    const val MAX_TICKETS = 50_000L

    /** No node holds this account, so the question goes to the default node, which will not know the ticket. */
    const val NO_ACCOUNT_CLAIMED = 0L
  }
}
