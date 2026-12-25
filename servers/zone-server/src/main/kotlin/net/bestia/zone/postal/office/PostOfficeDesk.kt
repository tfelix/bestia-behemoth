package net.bestia.zone.postal.office

import net.bestia.protocol.OperationErrorProto.OpError
import net.bestia.protocol.ParcelProto
import net.bestia.zone.account.persistence.MasterRepository
import net.bestia.zone.account.persistence.findByIdOrThrow
import net.bestia.zone.battle.ecs.effects.StatusEffects
import net.bestia.zone.battle.ecs.level.Level
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.item.ecs.CarryCapacity
import net.bestia.zone.item.ecs.Equipment
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.item.ecs.ItemOwner
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.message.OperationErrorSMSG
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.entity.ecs.PlayerStructureIdentity
import net.bestia.zone.postal.courier.CourierService
import net.bestia.zone.postal.office.upgrade.OfficeUpgradeService
import net.bestia.zone.postal.parcel.ParcelService
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.townsfolk.conversation.ServiceCounter
import net.bestia.zone.townsfolk.conversation.Speaker
import net.bestia.zone.util.AccountId
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate

/**
 * The post office counter. A postmaster at work opens the post office window instead of a conversation, as a
 * merchant at work opens the shop, and so does clicking a player-built office. Called on the tick; the master's
 * row is read and written in a job.
 */
@Service
class PostOfficeDesk(
  private val offices: PostOffices,
  private val postmasters: PostmasterCounters,
  private val masters: MasterRepository,
  private val connections: ConnectionInfoService,
  private val jobs: AsyncJobExecutor,
  private val transactions: TransactionTemplate,
  private val out: OutMessageProcessor,
  private val parcels: ParcelService,
  private val world: WorldView,
  private val itemTemplates: ItemTemplateRegistry,
  private val couriers: CourierService,
  private val upgrades: OfficeUpgradeService,
  private val deliveries: List<OfficeDeliveries> = emptyList(),
) : ServiceCounter {

  /** One line of a parcel being weighed or sent: what the bag shows, not what the database holds. */
  data class Line(val playerItemId: Long, val amount: Int) {
    companion object {
      fun allOf(items: List<ParcelProto.ParcelItem>): List<Line> {
        return items.map { Line(it.playerItemId, it.amount) }
      }
    }
  }

  /** @return true when the window is on its way, false when this is not a postmaster at work. */
  override fun serve(accountId: AccountId, speaker: Speaker): Boolean {
    val counter = postmasters.counterOf(speaker)?.takeIf { it.office != null } ?: return false

    return open(accountId, counter)
  }

  /** @return false when [counter] is closed. */
  fun open(accountId: AccountId, counter: PostCounter): Boolean {
    val office = counter.office ?: return false
    val masterId = connections.getMasterId(accountId)

    jobs.submit(masterId) { answer(accountId, masterId, counter, office, newHome = null) }

    return true
  }

  fun setHome(accountId: AccountId, counter: PostCounter) {
    val office = counter.office ?: return
    val masterId = connections.getMasterId(accountId)

    jobs.submit(masterId) { answer(accountId, masterId, counter, office, newHome = office.settlement) }
  }

  fun quote(accountId: AccountId, counter: PostCounter, recipientName: String, lines: List<Line>, gold: Long) {
    val office = counter.office ?: return closed(accountId)
    val goods = goodsOf(accountId, lines) ?: return refuse(accountId, OpError.REQUEST_REFUSED)
    if (goods.any { itemTemplates.isBound(it.itemId) }) return refuse(accountId, OpError.ITEM_BOUND)

    jobs.submit(connections.getMasterId(accountId)) {
      when (val outcome = parcels.quote(office, recipientName, goods, gold)) {
        is ParcelService.Outcome.Quoted -> out.sendToPlayer(accountId, ParcelQuoteSMSG(outcome.quote))
        is ParcelService.Outcome.Refused -> refuse(accountId, outcome.code, outcome.args)
      }
    }
  }

  fun send(
    accountId: AccountId,
    counter: PostCounter,
    recipientName: String,
    lines: List<Line>,
    coachOnly: Boolean,
    gold: Long,
    codPrice: Long,
  ) {
    val office = counter.office ?: return closed(accountId)
    val goods = goodsOf(accountId, lines) ?: return refuse(accountId, OpError.REQUEST_REFUSED)
    if (goods.any { itemTemplates.isBound(it.itemId) }) return refuse(accountId, OpError.ITEM_BOUND)
    val customer = customerOf(accountId)

    jobs.submit(customer.masterId) {
      when (val outcome = parcels.send(customer, office, recipientName, goods, coachOnly, gold, codPrice)) {
        is ParcelService.Outcome.Quoted -> out.sendToPlayer(accountId, ParcelSentSMSG(outcome.quote))
        is ParcelService.Outcome.Refused -> refuse(accountId, outcome.code, outcome.args)
      }
    }
  }

  /** On the tick, which knows what the bag can still take. */
  fun collect(world: World, accountId: AccountId, counter: PostCounter, parcelId: Long, slotIds: List<Long>) {
    val office = counter.office ?: return closed(accountId)
    val customer = customerOf(accountId)
    val freeWeight = freeWeightOf(world, customer.liveEntityId) ?: return

    jobs.submit(customer.masterId) {
      parcels.collect(customer, office, parcelId, slotIds, freeWeight)?.let { refuse(accountId, it.code, it.args) }
      showParcels(accountId, customer.masterId, counter, office)
    }
  }

  fun forward(accountId: AccountId, counter: PostCounter, parcelId: Long, confirm: Boolean) {
    val office = counter.office ?: return closed(accountId)
    val customer = customerOf(accountId)

    jobs.submit(customer.masterId) {
      when (val outcome = parcels.forward(customer, office, parcelId, confirm)) {
        is ParcelService.Outcome.Quoted ->
          if (confirm) showParcels(accountId, customer.masterId, counter, office)
          else out.sendToPlayer(accountId, ParcelQuoteSMSG(outcome.quote, forwardParcelId = parcelId))
        is ParcelService.Outcome.Refused -> refuse(accountId, outcome.code, outcome.args)
      }
    }
  }

  fun refuseParcel(accountId: AccountId, counter: PostCounter, parcelId: Long) {
    val office = counter.office ?: return closed(accountId)
    val customer = customerOf(accountId)

    jobs.submit(customer.masterId) {
      parcels.refuse(customer, parcelId)?.let { refuse(accountId, it.code, it.args) }
      showParcels(accountId, customer.masterId, counter, office)
    }
  }

  /** On the tick, which knows what the courier's bag can still take. */
  fun takeParcels(world: World, accountId: AccountId, counter: PostCounter, parcelIds: List<Long>) {
    val office = counter.office ?: return closed(accountId)
    // A master answers for its bestias: struck off, none of them carries either.
    val masterEntityId = connections.getSelectedMasterEntityId(accountId)
    if (world.get(masterEntityId, StatusEffects::class)?.hasEffect(StatusEffectId.STRUCK_OFF.id) == true) {
      return refuse(accountId, OpError.COURIER_STRUCK_OFF)
    }
    val customer = customerOf(accountId)
    val freeWeight = freeWeightOf(world, customer.liveEntityId) ?: return
    val level = world.get(customer.liveEntityId, Level::class)?.level ?: 1
    val courier = CourierService.Courier(customer.masterId, customer.liveEntityId, freeWeight, level, customer.playerBestiaId)

    jobs.submit(courier.masterId) {
      couriers.take(courier, office, parcelIds)?.let { refuse(accountId, it.code, it.args) }
      showRouteBoard(accountId, counter, office)
    }
  }

  private fun freeWeightOf(world: World, entityId: EntityId): Int? {
    val bag = world.get(entityId, Inventory::class) ?: return null
    val capacity = world.get(entityId, CarryCapacity::class) ?: return null

    return capacity.max - bag.totalWeight
  }

  private fun goodsOf(accountId: AccountId, lines: List<Line>): List<ParcelService.Goods>? {
    return goodsIn(connections.getActiveEntityId(accountId), lines)
  }

  /**
   * What [lines] name in the live bag of [entityId], worn gear left out. Null when any of it is not there, or when
   * an item is named twice: so no request costs more than the bag has items.
   */
  fun goodsIn(entityId: EntityId, lines: List<Line>): List<ParcelService.Goods>? {
    if (lines.distinctBy { it.playerItemId }.size != lines.size) return null

    return world.read {
      val bag = get(entityId, Inventory::class) ?: return@read null
      val worn = get(entityId, Equipment::class)
      lines.map { line ->
        val held = bag.byPlayerItemId(line.playerItemId)
          ?.takeUnless { it.equipped || worn?.isWorn(it.uniqueId) == true || it.amount < line.amount }
          ?: return@read null
        ParcelService.Goods(held.itemId, held.uniqueId, line.amount, held.weight, held.provenance)
      }
    }
  }

  private fun customerOf(accountId: AccountId): ParcelService.Customer {
    // Whoever stands at the counter pays and receives: the master, or the bestia it drives.
    val actorId = connections.getActiveEntityId(accountId)
    val owner = world.read { ItemOwner.of(this, actorId) }

    return ParcelService.Customer(owner?.masterId ?: connections.getMasterId(accountId), actorId, owner?.playerBestiaId)
  }

  private fun showParcels(accountId: AccountId, masterId: Long, counter: PostCounter, office: PostOffices.Office) {
    out.sendToPlayer(accountId, ParcelsSMSG(counter.entityId, parcels.parcelsOf(masterId, office)))
  }

  private fun showRouteBoard(
    accountId: AccountId,
    counter: PostCounter,
    office: PostOffices.Office,
    delivered: CourierService.Delivery? = null,
  ) {
    out.sendToPlayer(accountId, RouteBoardSMSG(counter.entityId, couriers.routeBoard(office), delivered))
  }

  private fun closed(accountId: AccountId) {
    refuse(accountId, OpError.POST_OFFICE_CLOSED)
  }

  private fun refuse(accountId: AccountId, code: OpError, args: List<String> = emptyList()) {
    out.sendToPlayer(accountId, OperationErrorSMSG(code, args))
  }

  private fun answer(
    accountId: AccountId,
    masterId: Long,
    counter: PostCounter,
    office: PostOffices.Office,
    newHome: Int?,
  ) {
    val home = transactions.execute {
      val master = masters.findByIdOrThrow(masterId)
      newHome?.let { master.homePostOffice = it }
      offices.homeOf(master.homePostOffice, master.homeSettlementName)
    }
    val homeName = home?.let { offices.officeOf(it)?.name }.orEmpty()
    val upgrade = world.read {
      get(counter.entityId, PlayerStructureIdentity::class)?.structureId?.let(upgrades::progressOf)
    }

    out.sendToPlayer(
      accountId,
      PostOfficeOpenSMSG(counter.entityId, office.name, office.level, homeName, home == office.settlement, upgrade)
    )
    val customer = customerOf(accountId)
    val courier = CourierService.Courier(masterId, customer.liveEntityId, freeWeight = 0, playerBestiaId = customer.playerBestiaId)
    val delivered = couriers.deliver(courier, office)
    deliveries.forEach { it.deliverAt(masterId, connections.getSelectedMasterEntityId(accountId), office.settlement) }
    showParcels(accountId, masterId, counter, office)
    showRouteBoard(accountId, counter, office, delivered)
  }
}
