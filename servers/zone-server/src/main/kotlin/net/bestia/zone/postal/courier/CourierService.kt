package net.bestia.zone.postal.courier

import net.bestia.protocol.OperationErrorProto.OpError
import net.bestia.zone.account.persistence.MasterRepository
import net.bestia.zone.battle.StatusEffectService
import net.bestia.zone.battle.ecs.effects.StatusEffects
import net.bestia.zone.battle.persistence.StatusEffectPersistenceService
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.cluster.JobLeases
import net.bestia.zone.economy.CommodityItems
import net.bestia.zone.economy.WorldReserve
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.entity.GameMetrics.CoinSource
import net.bestia.zone.gamelog.GameEvent
import net.bestia.zone.gamelog.GameEventKind
import net.bestia.zone.gamelog.GameLog
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.honor.HonorableCitizen
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.item.ItemProvenance
import net.bestia.zone.item.container.InventoryService
import net.bestia.zone.item.container.ReservedItem
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.item.ecs.SpilledProperty
import net.bestia.zone.item.ecs.LiveInventoryMirror
import net.bestia.zone.item.enchant.ActiveItemEnchantment
import net.bestia.zone.item.enchant.ItemEnchantmentId
import net.bestia.zone.item.loot.LootItemEntitySpawner
import net.bestia.zone.item.persistence.ItemContainer
import net.bestia.zone.item.persistence.ItemInstanceRepository
import net.bestia.zone.item.persistence.ItemRepository
import net.bestia.zone.item.persistence.findByIdentifierOrThrow
import net.bestia.zone.persistence.executeEach
import net.bestia.zone.postal.office.PostOffices
import net.bestia.zone.postal.parcel.Freight
import net.bestia.zone.postal.parcel.ParcelService
import net.bestia.zone.postal.parcel.ParcelService.Outcome
import net.bestia.zone.postal.parcel.RouteDanger
import net.bestia.zone.postal.persistence.Parcel
import net.bestia.zone.postal.persistence.ParcelRepository
import net.bestia.zone.postal.seal.PostalSeal
import net.bestia.zone.util.EntityId
import net.bestia.zone.util.PlayerBestiaId
import org.springframework.boot.context.event.ApplicationReadyEvent
import org.springframework.context.event.EventListener
import org.springframework.data.repository.findByIdOrNull
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

/**
 * Player couriers: the route board, the sealed mail sack and its delivery. See "Carrying the Mail" on the postal
 * page of the design docs. Off the tick, like [net.bestia.zone.postal.parcel.ParcelService].
 */
@Service
class CourierService(
  private val parcels: ParcelRepository,
  private val masters: MasterRepository,
  private val offices: PostOffices,
  private val inventoryService: InventoryService,
  private val itemRepository: ItemRepository,
  private val itemInstances: ItemInstanceRepository,
  private val lootItems: LootItemEntitySpawner,
  private val commodityItems: CommodityItems,
  private val reserve: WorldReserve,
  private val parcelService: ParcelService,
  private val statusEffects: StatusEffectService,
  private val storedEffects: StatusEffectPersistenceService,
  private val world: WorldView,
  private val transactions: TransactionTemplate,
  private val honorableCitizen: HonorableCitizen,
  private val routes: RouteDanger,
  private val clock: Clock = Clock.systemUTC(),
  private val leases: JobLeases = JobLeases.ALL_HELD,
  private val liveBags: LiveInventoryMirror = LiveInventoryMirror(world),
  private val gameLog: GameLog = GameLog.SILENT,
) {

  /** Fallen sacks by id, with the danger of their road; filled before a sack touches the ground. */
  private val fallenSackDanger = ConcurrentHashMap<Long, Int>()

  /** Every sealed sack by id, with the office it goes to, so a bestia courier knows its way on the tick. */
  private val sackDestinations = ConcurrentHashMap<Long, Int>()

  /** A master at a route board, with what its bag can still take and its level, which caps the roads it takes. */
  data class Courier(
    val masterId: Long,
    val liveEntityId: EntityId,
    val freeWeight: Int,
    val level: Int = 1,
    /** Set when a bestia carries: the sack goes into its bag and the pay too. */
    val playerBestiaId: PlayerBestiaId? = null,
  )

  data class BoardLine(
    val parcelId: Long,
    val destinationName: String,
    val weightUnits: Int,
    val pay: Long,
    val latestArrival: Instant,
    /** The highest level of the wild bestias along the road. */
    val dangerLevel: Int,
  )

  /** What a courier was paid for the parcels it brought. */
  data class Delivery(val parcels: Int, val pay: Long)

  @Transactional(readOnly = true)
  fun routeBoard(at: PostOffices.Office): List<BoardLine> {
    val now = clock.instant()

    return parcels.findByOriginOfficeAndSackInstanceIdIsNullOrderByLatestArrival(at.settlement)
      .filter { it.isOnBoard(now) }
      .map {
        val danger = dangerOf(it.originOffice, it.destinationOffice)
        BoardLine(it.id, officeName(it.destinationOffice), it.weightUnits, Freight.courierPay(it.freightFee), it.latestArrival, danger)
      }
  }

  /** Puts [parcelIds], all bound for one office, into a new sealed sack. @return why not, or null once it is in the bag */
  fun take(courier: Courier, at: PostOffices.Office, parcelIds: List<Long>): Outcome.Refused? {
    val now = clock.instant()

    val taken = transactions.execute {
      val wanted = parcelIds.distinct().map { parcels.findLockedById(it) ?: return@execute HAND_MADE }
      // The board only shows parcels that are on it, so anything else is a hand-made packet.
      if (wanted.isEmpty() || wanted.any { !it.isOnBoard(now) || it.originOffice != at.settlement }) return@execute HAND_MADE
      if (wanted.map { it.destinationOffice }.distinct().size != 1) return@execute HAND_MADE

      val weight = wanted.sumOf { it.weightUnits }
      if (weight > courier.freeWeight) return@execute Outcome.Refused(OpError.ROUTE_TOO_HEAVY)
      if (!RouteLevel.mayCarry(courier.level, dangerOf(at.settlement, wanted.first().destinationOffice))) {
        return@execute Outcome.Refused(OpError.ROUTE_TOO_DANGEROUS)
      }

      Sacked(sealSack(courier, wanted, weight))
    }

    val sack = (taken as? Sacked)?.sack ?: return taken as? Outcome.Refused ?: HAND_MADE
    liveBags.grant(courier.liveEntityId, listOf(sack))

    return null
  }

  /**
   * Hands over every sack [courier] carries to [at], before the deadline, and pays the courier its share.
   * @return null when it carries nothing for here
   */
  fun deliver(courier: Courier, at: PostOffices.Office): Delivery? {
    val now = clock.instant()
    val coinId = commodityItems.coinItemId() ?: return null

    val delivered = transactions.execute {
      val carried = parcels.findByCourierMasterIdAndDestinationOffice(courier.masterId, at.settlement)
        .filter { it.sackInstanceId != null && it.courierBestiaId == courier.playerBestiaId && !it.hasArrived(now) }
      if (carried.isEmpty()) return@execute null

      val sacks = carried.mapNotNull { it.sackInstanceId }.distinct()
      sacks.forEach { inventoryService.destroyInstance(courier.masterId, it, courier.playerBestiaId) }
      sacks.forEach(sackDestinations::remove)
      val pay = carried.sumOf { Freight.courierPay(it.freightFee) }
      carried.forEach { it.deliver(now) }
      if (pay > 0) inventoryService.grantToOwner(courier.masterId, courier.playerBestiaId, coinId, pay.toInt())

      Handed(Delivery(carried.size, pay), sacks)
    } ?: return null

    gameLog.record(
      GameEvent(GameEventKind.PARCEL_DELIVERED, courier.masterId, amount = delivered.delivery.parcels.toLong())
    )
    // Past the commit, like every move between the database and a live bag.
    removeFromLiveBag(courier.liveEntityId, delivered.sacks)
    liveBags.grant(courier.liveEntityId, listOf(ReservedItem.stack(coinId, delivered.delivery.pay.toInt(), weight = 0)))
    world.read { reserve.charge(delivered.delivery.pay.toDouble(), CoinSource.COURIER) }

    return delivered.delivery
  }

  /**
   * A courier who missed the deadline is paid nothing and struck off; the seal already sent the parcels on, as
   * their latest arrival has passed. This happens whether the courier is in the world or not.
   */
  @Scheduled(fixedDelay = 60_000L)
  fun strikeOffLate() {
    if (!leases.holds(JobLeases.DUE_DATES)) return

    val now = clock.instant()

    transactions.executeEach(lateParcels(now).keys) { takeSacksOf(it, now) }.forEach(::strikeOff)
  }

  private fun lateParcels(now: Instant): Map<Carrier, List<Parcel>> {
    return parcels.findByCourierMasterIdIsNotNullAndLatestArrivalLessThanEqual(now)
      .groupBy { Carrier(it.courierMasterId!!, it.courierBestiaId) }
  }

  /** @return whom to strike off, or null when the master was deleted, and the sacks with its bag */
  private fun takeSacksOf(carrier: Carrier, now: Instant): LateCourier? {
    val carried = lateParcels(now)[carrier] ?: return null
    val sacks = carried.mapNotNull { it.sackInstanceId }.distinct()
    sacks.forEach(sackDestinations::remove)
    carried.forEach(Parcel::leaveSack)

    // A bestia that missed the deadline strikes off its master, who answers for it.
    val master = masters.findByIdOrNull(carrier.masterId) ?: return null
    sacks.forEach { inventoryService.destroyInstance(carrier.masterId, it, carrier.bestiaId) }

    return LateCourier(master.entityId, sacks, carrier.bestiaId)
  }

  /**
   * The sacks of a killed courier fall where it died, still sealed, and the seal starts its return. Nobody carries
   * their parcels until somebody picks a sack up.
   */
  fun dropSacks(courierMasterId: Long, sacks: List<Long>, fellAt: Vec3L, bestiaId: PlayerBestiaId? = null) {
    val now = clock.instant()

    val fallen = transactions.execute {
      val sackItemId = itemRepository.findByIdentifierOrThrow(MAIL_SACK).id
      sacks.mapNotNull { sackId ->
        val removed = inventoryService.removeNamedFromOwner(courierMasterId, bestiaId, sackItemId, 1, sackId, null)
        val sack = removed?.instance ?: return@mapNotNull null
        val sacked = parcels.findBySackInstanceId(sackId)
        sacked.forEach { it.courierMasterId = null; it.courierBestiaId = null }
        sacked.firstOrNull()?.let { fallenSackDanger[sackId] = dangerOf(it.originOffice, it.destinationOffice) }
        FallenSack(sackItemId, sackId, sack.enchantments(now), sack.heldWeight)
      }
    }.orEmpty()

    world.read {
      fallen.forEach { sack ->
        lootItems.spawnLootItem(
          this, itemId = sack.itemId, amount = 1, pos = fellAt, uniqueId = sack.sackId, enchantments = sack.seal,
          heldWeight = sack.heldWeight,
        )
      }
    }
  }

  /** Whoever picked up a fallen sack carries it now, with the same deadline and the full pay. */
  @Transactional
  fun takeOver(sackId: Long, courierMasterId: Long, bestiaId: PlayerBestiaId? = null) {
    fallenSackDanger.remove(sackId)
    parcels.findBySackInstanceId(sackId).forEach {
      it.courierMasterId = courierMasterId
      it.courierBestiaId = bestiaId
    }
  }

  /** The office a sealed sack goes to. Safe on the tick. */
  fun destinationOfSack(sackId: Long): Int? = sackDestinations[sackId]

  /** The sacks already on the road when the server started, so their couriers know where they go. */
  @EventListener(ApplicationReadyEvent::class)
  @Transactional(readOnly = true)
  fun rememberSackDestinations() {
    parcels.findBySackInstanceIdIsNotNull().forEach { sackDestinations[it.sackInstanceId!!] = it.destinationOffice }
  }

  /**
   * Takes the best load on the route board for a courier that picks for itself, such as a bestia: the destination
   * with the most pay whose road its level allows, as many of its parcels as its bag carries.
   *
   * @return why not, or null once a sack is in the bag
   */
  fun takeBestFor(courier: Courier, at: PostOffices.Office): Outcome.Refused? {
    val now = clock.instant()
    val load = transactions.execute {
      parcels.findByOriginOfficeAndSackInstanceIdIsNullOrderByLatestArrival(at.settlement)
        .filter { it.isOnBoard(now) }
        .groupBy { it.destinationOffice }
        .filterKeys { RouteLevel.mayCarry(courier.level, dangerOf(at.settlement, it)) }
        .values
        .map { waiting -> fittingIn(waiting, courier.freeWeight) }
        .maxByOrNull { taken -> taken.sumOf { Freight.courierPay(it.freightFee) } }
        ?.map { it.id }
    }.orEmpty()
    if (load.isEmpty()) return Outcome.Refused(OpError.ROUTE_TOO_HEAVY)

    return take(courier, at, load)
  }

  private fun fittingIn(waiting: List<Parcel>, freeWeight: Int): List<Parcel> {
    var room = freeWeight
    return waiting.filter { parcel -> (parcel.weightUnits <= room).also { if (it) room -= parcel.weightUnits } }
  }

  /** The danger of a fallen sack's road, so whoever picks it up obeys the board's rules. Safe on the tick. */
  fun dangerOfFallenSack(sackId: Long): Int = fallenSackDanger[sackId] ?: 0

  private fun dangerOf(fromOffice: Int, toOffice: Int): Int = routes.between(fromOffice, toOffice)?.dangerLevel ?: 0

  /**
   * A Dispel broke the seal of a fallen sack. Its goods spill around [at] as plain ground items, and taking them is
   * stealing. The goods are lost to the senders, but each gets the freight fee back, since no courier earned it.
   * Gold travels as a post note, which a robber cannot cash: it goes back to the sender with the fee.
   */
  fun spill(sackId: Long, at: Vec3L) {
    val coinId = commodityItems.coinItemId() ?: return

    val spilled = transactions.execute {
      val coin = itemRepository.findByIdOrNull(coinId) ?: return@execute null
      val robbed = parcels.findBySackInstanceId(sackId)
      val goods = robbed.flatMap { parcel ->
        val senderLevel = honorableCitizen.levelOf(parcel.senderMasterId)
        val (notes, items) = parcel.container.removeAllFree().partition { it.template.id == coinId }
        val gold = notes.sumOf { it.amount }
        parcelService.postInstant(parcel.senderMasterId, POST) { it.addStackable(coin, parcel.freightFee.toInt() + gold) }
        parcels.delete(parcel)

        items.map { spilledGoods(it, senderLevel) }
      }
      itemInstances.deleteById(sackId)
      sackDestinations.remove(sackId)

      Spill(goods, refunds = robbed.sumOf { it.freightFee })
    } ?: return

    world.read {
      spilled.goods.forEach { goods ->
        val lying = lootItems.spawnLootItem(
          this, itemId = goods.itemId, amount = goods.amount, pos = at, uniqueId = goods.uniqueId,
          provenance = goods.provenance, itemLevel = goods.itemLevel,
        )
        // No owner: the post already paid the senders back, so taking their goods back is stealing too.
        add(lying, SpilledProperty(goods.itemLevel, ownerHonorableCitizen = goods.senderHonorableCitizen))
      }
      reserve.charge(spilled.refunds.toDouble(), CoinSource.FREIGHT)
    }
  }

  private data class Spill(val goods: List<SpilledGoods>, val refunds: Long)

  private data class SpilledGoods(
    val itemId: Long,
    val amount: Int,
    val uniqueId: Long,
    val provenance: ItemProvenance?,
    val itemLevel: Int,
    val senderHonorableCitizen: Int,
  )

  private fun spilledGoods(detached: ItemContainer.DetachedItem, senderHonorableCitizen: Int): SpilledGoods {
    val instance = detached.instance

    return SpilledGoods(
      itemId = detached.template.id,
      amount = detached.amount,
      uniqueId = instance?.id ?: 0L,
      provenance = instance?.provenance ?: detached.provenance,
      itemLevel = instance?.itemLevel ?: detached.template.baseLevel,
      senderHonorableCitizen = senderHonorableCitizen,
    )
  }

  /** A fallen sack nobody picked up: its parcels wait at their origin again, due at the same latest arrival. */
  @Transactional
  fun returnToBoard(sackId: Long) {
    parcels.findBySackInstanceId(sackId).forEach(Parcel::leaveSack)
    itemInstances.deleteById(sackId)
    sackDestinations.remove(sackId)
  }

  private data class FallenSack(
    val itemId: Long,
    val sackId: Long,
    val seal: List<ActiveItemEnchantment>,
    val heldWeight: Int?,
  )

  private data class Carrier(val masterId: Long, val bestiaId: PlayerBestiaId?)

  private data class LateCourier(val masterEntityId: EntityId, val sacks: List<Long>, val bestiaId: PlayerBestiaId?)

  private fun strikeOff(late: LateCourier) {
    removeFromLiveBag(late.bestiaId?.let(::bestiaEntityOf) ?: late.masterEntityId, late.sacks)
    val inWorld = world.modify(late.masterEntityId) { id ->
      if (!has(id, StatusEffects::class)) return@modify false
      statusEffects.applyEffect(this, id, StatusEffectId.STRUCK_OFF, level = 1)
    } == true

    if (!inWorld) {
      storedEffects.seed(late.masterEntityId, StatusEffectId.STRUCK_OFF)
    }
  }

  private data class Sacked(val sack: ReservedItem)

  private data class Handed(val delivery: Delivery, val sacks: List<Long>)

  private fun removeFromLiveBag(entityId: EntityId, sacks: List<Long>) {
    world.modify(entityId) { id ->
      val bag = get(id, Inventory::class) ?: return@modify
      sacks.forEach { bag.removeByUniqueId(it) }
    }
  }

  /** The bestia's entity while it is in the world, to take a sack out of its live bag. */
  private fun bestiaEntityOf(playerBestiaId: PlayerBestiaId): EntityId? {
    return world.read {
      var found: EntityId? = null
      query(OwnedBestia::class).each { id -> if (get<OwnedBestia>().playerBestiaId == playerBestiaId) found = id }
      found
    }
  }

  private fun sealSack(courier: Courier, wanted: List<Parcel>, weight: Int): ReservedItem {
    val template = itemRepository.findByIdentifierOrThrow(MAIL_SACK)
    val sack = inventoryService.mintInstanceForOwner(courier.masterId, courier.playerBestiaId, template)
    sack.heldWeight = weight
    val seal = ActiveItemEnchantment(ItemEnchantmentId.POSTAL_SEAL, PostalSeal.STRENGTH)
    sack.enchant(seal)

    sackDestinations[sack.id] = wanted.first().destinationOffice
    wanted.forEach { parcel ->
      parcel.sackInstanceId = sack.id
      parcel.courierMasterId = courier.masterId
      parcel.courierBestiaId = courier.playerBestiaId
    }

    return ReservedItem(
      offerSlotId = 0L, itemId = template.id, amount = 1, weight = weight, uniqueId = sack.id, stackable = false,
      durability = 0, maxDurability = 0, slots = 0, upgradeLevel = 0, itemLevel = template.baseLevel,
      rolledStats = emptyList(), enchantments = listOf(seal),
    )
  }

  private fun officeName(settlement: Int): String {
    return world.read { offices.officeOf(settlement)?.name }.orEmpty()
  }

  companion object {
    const val MAIL_SACK = "mail_sack"

    /** Who a refund comes from, as the auction house signs its own mail. */
    const val POST = "Postal Service"

    private val HAND_MADE = Outcome.Refused(OpError.REQUEST_REFUSED)
  }
}
