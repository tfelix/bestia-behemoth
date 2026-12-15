package net.bestia.api.live

import net.bestia.api.auth.TicketOwners
import net.bestia.api.cache.AnswerCache
import net.bestia.api.cache.TileCache
import net.bestia.api.map.ChartedBlocksCache
import net.bestia.api.map.MarkerStore
import net.bestia.api.metrics.LiveMetrics
import net.bestia.bus.StreamEntry
import net.bestia.bus.contract.ZoneEvent
import net.bestia.bus.valkey.ValkeyStreamReader
import org.springframework.boot.context.event.ApplicationReadyEvent
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Component

/**
 * Follows the zone's event stream: every event goes to the account's open sockets, and all but chat drop its cached
 * answers. Each instance follows the whole stream, because any of them may hold a socket of the account.
 */
@Component
class EventFanOut(
  private val events: ValkeyStreamReader<ZoneEvent>,
  private val sessions: LiveSessions,
  private val answers: AnswerCache,
  private val tiles: TileCache,
  private val markers: MarkerStore,
  private val charts: ChartedBlocksCache,
  private val tickets: TicketOwners,
  private val metrics: LiveMetrics,
) {

  @EventListener(ApplicationReadyEvent::class)
  fun start() {
    events.tail("fan-out", ::deliver)
  }

  fun deliver(streamed: StreamEntry<ZoneEvent>) {
    val event = streamed.payload
    // A chat line changes no answer, and a busy guild would otherwise keep its members' caches empty.
    metrics.event(event::class.simpleName.orEmpty())
    if (event is ZoneEvent.MapMarkersChanged) {
      markers.apply(event)
      tellMarkersChanged(streamed.id, event)
      return
    }
    if (event !is ZoneEvent.ChatLine) {
      answers.forget(event.accountId)
      metrics.invalidated(LiveMetrics.Invalidation.ANSWERS)
    }
    if (event is ZoneEvent.ChartsChanged) {
      tiles.forgetMaster(event.masterId)
      charts.forget(event.masterId)
      metrics.invalidated(LiveMetrics.Invalidation.TILES)
    }
    // Leaving the world closed the socket, and its ticket died with it.
    if (event is ZoneEvent.Presence && !event.inWorld) {
      tickets.forgetAccount(event.accountId)
      metrics.invalidated(LiveMetrics.Invalidation.TICKETS)
    }

    sessions.send(event.accountId, WebClientSocketHandler.EventFrame(event = LiveEvent.of(streamed)))
  }

  /** Only the revision goes to the apps: a public event reaches every socket, and a marker may be one master's. */
  private fun tellMarkersChanged(streamId: String, event: ZoneEvent.MapMarkersChanged) {
    val name = ZoneEvent.MapMarkersChanged::class.simpleName.orEmpty()
    val frame =
      WebClientSocketHandler.EventFrame(event = LiveEvent(streamId, name, mapOf("revision" to event.revision)))
    val accounts = if (event.accountId == ZoneEvent.EVERYBODY) sessions.accountIds() else listOf(event.accountId)
    accounts.forEach { sessions.send(it, frame) }
  }
}
