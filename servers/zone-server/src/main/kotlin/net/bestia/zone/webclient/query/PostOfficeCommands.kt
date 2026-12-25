package net.bestia.zone.webclient.query

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.protocol.OperationErrorProto.OpError
import net.bestia.bus.contract.BusReply
import net.bestia.bus.contract.BusReply.Status
import net.bestia.bus.contract.ZoneAnswer
import net.bestia.bus.contract.ZoneQuery
import net.bestia.zone.blackboard.BestiaEntities
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.item.ecs.CarryCapacity
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.message.AccountTaskExecutor
import net.bestia.zone.postal.office.PostCounters
import net.bestia.zone.postal.office.PostOfficeDesk
import net.bestia.zone.postal.office.PostOffices
import net.bestia.zone.postal.parcel.ParcelService
import net.bestia.zone.util.EntityId
import net.bestia.zone.util.PlayerBestiaId
import org.springframework.stereotype.Service

/**
 * The post office from the web client, through one of the master's bestias that stands at an office: the app
 * acts as that bestia would at the counter, from its own bag. The master is not there, so its bag never counts.
 * Writes run in the account's inbox, ordered with what the game client sends.
 */
@Service
class PostOfficeCommands(
  private val owned: OwnedMasters,
  private val parcels: ParcelService,
  private val counters: PostCounters,
  private val desk: PostOfficeDesk,
  private val bestias: BestiaEntities,
  private val templates: ItemTemplateRegistry,
  private val world: WorldView,
  private val inbox: AccountTaskExecutor,
) {

  /** A bestia at a counter, as the app asked for it. */
  private data class AtCounter(val entityId: EntityId, val office: PostOffices.Office, val customer: ParcelService.Customer)

  fun parcels(correlationId: String, accountId: Long, query: ZoneQuery.Parcels): BusReply {
    owned.find(accountId, query.masterId) ?: return BusReply.of(correlationId, Status.NOT_FOUND)

    val at = query.playerBestiaId?.let { atCounter(query.masterId, it) }
    val answer = parcels.parcelsOf(query.masterId, at?.office).map { parcel ->
      ZoneAnswer.Parcels.Parcel(
        parcelId = parcel.parcelId,
        senderName = parcel.senderName,
        destinationName = parcel.destinationName,
        latestArrivalEpochMs = parcel.latestArrival.toEpochMilli(),
        arrived = parcel.arrived,
        returning = parcel.returning,
        goods = parcel.goods.map { ZoneAnswer.Parcels.Goods(identifierOf(it.itemId), it.amount, it.offerSlotId) },
        collectable = parcel.collectableHere,
        codDue = parcel.codDue,
      )
    }

    return BusReply.ok(
      correlationId,
      ZoneAnswer.Parcels(answer, workersOf(query.masterId), at?.office?.name, at?.let { bagOf(it.entityId) }.orEmpty()),
    )
  }

  fun collect(correlationId: String, accountId: Long, query: ZoneQuery.CollectParcel): BusReply {
    return inInbox(correlationId, accountId, query.masterId, query.playerBestiaId) { at ->
      val freeWeight = world.read { freeWeightOf(this, at.entityId) } ?: return@inInbox OpError.REQUEST_REFUSED
      parcels.collect(at.customer, at.office, query.parcelId, query.slotIds, freeWeight)?.code
    }
  }

  fun send(correlationId: String, accountId: Long, query: ZoneQuery.SendParcel): BusReply {
    return inInbox(correlationId, accountId, query.masterId, query.playerBestiaId) { at ->
      val lines = query.items.map { PostOfficeDesk.Line(it.playerItemId, it.amount) }
      val goods = desk.goodsIn(at.entityId, lines) ?: return@inInbox OpError.REQUEST_REFUSED
      if (goods.any { templates.isBound(it.itemId) }) return@inInbox OpError.ITEM_BOUND
      val outcome = parcels.send(at.customer, at.office, query.recipientName, goods, query.coachOnly, query.gold, query.codPrice)

      (outcome as? ParcelService.Outcome.Refused)?.code
    }
  }

  private fun inInbox(
    correlationId: String,
    accountId: Long,
    masterId: Long,
    bestiaId: Long,
    act: (AtCounter) -> OpError?,
  ): BusReply {
    var reply = BusReply.of(correlationId, Status.NOT_FOUND)
    inbox.onIo(accountId) {
      // Never let this throw: a failure in an account's inbox closes that account's game connection.
      reply = try {
        owned.find(accountId, masterId) ?: return@onIo
        val at = atCounter(masterId, bestiaId)
        BusReply.ok(correlationId, ZoneAnswer.PostalDone(if (at == null) NOT_AT_AN_OFFICE else act(at)?.name))
      } catch (e: Exception) {
        LOG.error(e) { "Post office request of master $masterId of account $accountId failed" }
        BusReply.of(correlationId, Status.BUSY, "internal error")
      }
    }.join()

    return reply
  }

  private fun atCounter(masterId: Long, bestiaId: Long): AtCounter? {
    val entityId = bestias.liveEntityOf(bestiaId) ?: return null
    val office = world.read {
      get(entityId, OwnedBestia::class)?.takeIf { it.masterId == masterId } ?: return@read null
      counters.openCounterNear(this, entityId)?.office
    } ?: return null

    return AtCounter(entityId, office, ParcelService.Customer(masterId, entityId, bestiaId))
  }

  /** The master's bestias that stand at an open post office now. */
  private fun workersOf(masterId: Long): List<ZoneAnswer.Parcels.Worker> {
    val officeOfBestia = world.read {
      val found = LinkedHashMap<PlayerBestiaId, String>()
      query(OwnedBestia::class).each { id ->
        val bestia = get<OwnedBestia>()
        if (bestia.masterId != masterId) return@each
        val office = counters.openCounterNear(this@read, id)?.office ?: return@each
        found[bestia.playerBestiaId] = office.name
      }
      found
    }

    // After the read: a name comes from the database, and the tick waits as long as this thread holds the world.
    return officeOfBestia.map { (bestiaId, office) -> ZoneAnswer.Parcels.Worker(bestiaId, bestias.nameOf(bestiaId), office) }
  }

  private fun bagOf(entityId: EntityId): List<ZoneAnswer.Parcels.BagLine> {
    return world.read {
      get(entityId, Inventory::class)?.getItems().orEmpty()
        .filter { !it.equipped }
        .map { ZoneAnswer.Parcels.BagLine(it.playerItemId, identifierOf(it.itemId), it.amount) }
    }
  }

  private fun freeWeightOf(world: World, entityId: EntityId): Int? {
    val bag = world.get(entityId, Inventory::class) ?: return null
    val capacity = world.get(entityId, CarryCapacity::class) ?: return null

    return capacity.max - bag.totalWeight
  }

  private fun identifierOf(itemId: Long): String = templates.identifierOf(itemId).orEmpty()

  private companion object {
    val LOG = KotlinLogging.logger { }

    /** Not an OpError: the app knows it before asking the game anything. */
    const val NOT_AT_AN_OFFICE = "BESTIA_NOT_AT_A_POST_OFFICE"
  }
}
