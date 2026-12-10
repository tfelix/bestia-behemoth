package net.bestia.zone.webclient

import net.bestia.zone.bestia.diary.BestiaHappened
import net.bestia.zone.webclient.query.OrdersOnTheBus
import net.bestia.bus.EventPublisher
import net.bestia.bus.contract.ZoneEvent
import net.bestia.zone.account.persistence.MasterRepository
import net.bestia.zone.account.persistence.PlayerBestiaRepository
import net.bestia.zone.battle.ecs.damage.OwnedBestiaDiedEvent
import net.bestia.zone.cartography.chart.ChartsChangedEvent
import net.bestia.zone.compendium.CompendiumChangedEvent
import net.bestia.zone.master.HomeFellEvent
import net.bestia.zone.master.bestia.BestiaAiConfigChangedEvent
import net.bestia.zone.notebook.NotebookChangedEvent
import net.bestia.zone.postal.LetterArrivedEvent
import net.bestia.zone.postal.parcel.ParcelArrivedEvent
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.prop.StructureCompletedEvent
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.travel.JourneyEndedEvent
import net.bestia.zone.travel.JourneyOrder
import net.bestia.zone.webclient.query.MapPlane
import org.springframework.context.event.EventListener
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Component
import org.springframework.transaction.event.TransactionPhase
import org.springframework.transaction.event.TransactionalEventListener

/**
 * Turns what happens in the zone into [ZoneEvent]s on the bus. Some of these are raised on the tick, so a listener
 * here only ever reads memory and hands over; anything that needs the database goes to a DB job first.
 */
@Component
class ZoneEventRelay(
  private val events: EventPublisher,
  private val connections: ConnectionInfoService,
  private val masters: MasterRepository,
  private val playerBestias: PlayerBestiaRepository,
  private val jobs: AsyncJobExecutor,
  private val plane: MapPlane,
) {

  /** Only while nobody plays the master: a player at the keyboard has just watched it happen. */
  @EventListener
  fun onBestiaDied(event: OwnedBestiaDiedEvent) {
    if (connections.hasActiveSession(event.accountId)) {
      return
    }

    jobs.submit(event.masterId) {
      val bestia = playerBestias.findByIdOrNull(event.playerBestiaId) ?: return@submit
      events.publish(
        ZoneEvent.BestiaDiedAway(
          event.accountId, event.masterId, event.playerBestiaId, bestia.name, bestia.bestia.identifier, event.lostForGood
        )
      )
    }
  }

  /** Death has its own event above; a state line is only for the away report. */
  @EventListener
  fun onBestiaHappened(happened: BestiaHappened) {
    if (happened.kind == BestiaHappened.Kind.DIED || happened.kind == BestiaHappened.Kind.STATE) return

    jobs.submit(happened.masterId) {
      val bestia = playerBestias.findByIdOrNull(happened.playerBestiaId) ?: return@submit
      val accountId = bestia.master.account.id
      events.publish(
        ZoneEvent.BestiaHappening(
          accountId = accountId,
          masterId = happened.masterId,
          playerBestiaId = happened.playerBestiaId,
          bestiaName = bestia.name,
          species = bestia.bestia.identifier,
          kind = happened.kind.name,
          place = happened.place,
          reason = happened.reason,
          whilePlaying = connections.hasActiveSession(accountId),
          items = happened.items,
        )
      )
    }
  }

  /** A bestia's, ordered by its player; a master's own journey is only ever walked while it is played. */
  @EventListener
  fun onJourneyEnded(event: JourneyEndedEvent) {
    if (event.order != JourneyOrder.PLAYER) return
    val accountId = event.accountId ?: return
    val whilePlaying = connections.hasActiveSession(accountId)
    val position = plane.pointOf(event.position)

    jobs.submit(accountId) {
      val bestia = playerBestias.findByEntityId(event.entityId) ?: return@submit
      events.publish(
        ZoneEvent.JourneyEnded(
          accountId = accountId,
          masterId = bestia.master.id,
          playerBestiaId = bestia.id,
          bestiaName = bestia.name,
          species = bestia.bestia.identifier,
          journeyName = event.name,
          failure = event.failure?.name,
          position = position,
          whilePlaying = whilePlaying,
        )
      )
    }
  }

  @EventListener
  fun onStructureCompleted(event: StructureCompletedEvent) {
    events.publish(ZoneEvent.ConstructionDone(event.ownerAccountId, event.ownerMasterId, event.kind))
  }

  @EventListener
  fun onHomeFell(event: HomeFellEvent) {
    for (master in event.masters) {
      events.publish(ZoneEvent.HomeFell(master.accountId, master.masterId, master.name, event.fallen, event.newHome))
    }
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
  fun onOrdersChanged(event: BestiaAiConfigChangedEvent) {
    val orders = OrdersOnTheBus.answerOf(event.playerBestiaId, event.stored)
    events.publish(
      ZoneEvent.OrdersChanged(
        event.accountId,
        event.masterId,
        event.playerBestiaId,
        orders.job,
        orders.courage,
        orders.fallbackJob,
        orders.overrides,
        orders.rules,
        orders.areaPlaceId,
        orders.chestPlaceId,
        orders.presetId,
        orders.ownOverrides,
        orders.careItems,
        orders.gatherFilter,
        orders.staysOutOfFights,
        orders.route,
      )
    )
  }

  /** Published by the compendium's own job, after its write committed. */
  @EventListener
  fun onCompendiumChanged(event: CompendiumChangedEvent) {
    events.publish(ZoneEvent.CompendiumChanged(event.accountId, event.masterId))
  }

  /** After the commit, so an app that lists the collection again at once sees the write. */
  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
  fun onNotebookChanged(event: NotebookChangedEvent) {
    events.publish(
      ZoneEvent.NotebookChanged(
        event.accountId, event.masterId, event.collection, event.key, event.revision, event.deleted, event.body
      )
    )
  }

  /** After the commit, so an app that refetches the map at once sees the new charts. */
  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
  fun onChartsChanged(event: ChartsChangedEvent) {
    jobs.submit(event.masterId) {
      val master = masters.findByIdOrNull(event.masterId) ?: return@submit
      events.publish(ZoneEvent.ChartsChanged(master.account.id, master.id))
    }
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  fun onLetterArrived(event: LetterArrivedEvent) {
    events.publish(
      ZoneEvent.LetterArrived(
        event.recipientAccountId, event.recipientMasterId, event.letter.letterId, event.letter.senderName,
        event.letter.subject,
      )
    )
  }

  @EventListener
  fun onParcelArrived(event: ParcelArrivedEvent) {
    events.publish(
      ZoneEvent.ParcelArrived(
        event.recipientAccountId, event.recipientMasterId, event.parcelId, event.senderName, event.officeName,
      )
    )
  }
}
