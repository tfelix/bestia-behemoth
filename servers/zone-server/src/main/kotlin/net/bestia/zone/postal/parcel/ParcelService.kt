package net.bestia.zone.postal.parcel

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.protocol.OperationErrorProto.OpError
import net.bestia.zone.account.persistence.Master
import net.bestia.zone.account.persistence.MasterRepository
import net.bestia.zone.account.persistence.findByIdOrThrow
import net.bestia.zone.cluster.JobLeases
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.economy.CommodityItems
import net.bestia.zone.economy.WorldReserve
import net.bestia.zone.entity.GameMetrics.CoinSource
import net.bestia.zone.item.container.InventoryService
import net.bestia.zone.item.container.ReservedItem
import net.bestia.zone.item.ecs.LiveInventoryMirror
import net.bestia.zone.item.persistence.ItemContainer
import net.bestia.zone.item.ItemProvenance
import net.bestia.zone.persistence.afterCommit
import net.bestia.zone.persistence.executeEach
import net.bestia.zone.postal.office.PostOffices
import net.bestia.zone.postal.persistence.Parcel
import net.bestia.zone.postal.persistence.ParcelRepository
import net.bestia.zone.util.EntityId
import net.bestia.zone.util.PlayerBestiaId
import org.springframework.context.ApplicationEventPublisher
import org.springframework.data.repository.findByIdOrNull
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Duration
import java.time.Instant

/**
 * Parcels: sent at a post office, carried by the coach, collected at the recipient's home office. See the postal
 * page of the design docs. Off the tick: every call reads or writes the database, and the world is only borrowed
 * for the offices, the road and the live bags.
 */
@Service
class ParcelService(
  private val parcels: ParcelRepository,
  private val masters: MasterRepository,
  private val offices: PostOffices,
  private val roads: RoadDistance,
  private val inventoryService: InventoryService,
  private val commodityItems: CommodityItems,
  private val world: WorldView,
  private val reserve: WorldReserve,
  private val events: ApplicationEventPublisher,
  private val transactions: TransactionTemplate,
  private val clock: Clock = Clock.systemUTC(),
  private val leases: JobLeases = JobLeases.ALL_HELD,
  private val liveBags: LiveInventoryMirror = LiveInventoryMirror(world),
) {

  /**
   * Who stands at a post office: a master, or one of its bestias when [playerBestiaId] is set. Only that one's bag
   * pays and receives, the live one through [liveEntityId] too. Mail is always the master's.
   */
  data class Customer(val masterId: Long, val liveEntityId: EntityId, val playerBestiaId: PlayerBestiaId? = null)

  /** One pile or copy the customer hands over, as its live bag holds it. */
  data class Goods(
    val itemId: Long,
    val uniqueId: Long,
    val amount: Int,
    val weight: Int,
    val provenance: ItemProvenance?,
  )

  data class Quote(
    val recipientName: String,
    val destinationName: String,
    val weightUnits: Int,
    val fee: Long,
    val latestArrival: Instant,
    /** Sent along as a post note. */
    val gold: Long = 0,
    val noteFee: Long = 0,
  ) {
    /** Everything the sender pays: the freight, the gold itself and the note fee. */
    val total: Long get() = fee + gold + noteFee
  }

  data class ParcelView(
    val parcelId: Long,
    val senderName: String,
    val destinationName: String,
    val latestArrival: Instant,
    val arrived: Boolean,
    val collectableHere: Boolean,
    val returning: Boolean,
    val refusable: Boolean,
    /** Cash on delivery still to pay before the first item. */
    val codDue: Long,
    val goods: List<ReservedItem>,
  )

  sealed interface Outcome {
    data class Quoted(val quote: Quote) : Outcome
    data class Refused(val code: OpError, val args: List<String> = emptyList()) : Outcome
  }

  fun quote(origin: PostOffices.Office, recipientName: String, goods: List<Goods>, gold: Long = 0): Outcome {
    val recipient = masters.findByName(recipientName.trim())
      ?: return Outcome.Refused(OpError.MAIL_RECIPIENT_UNKNOWN, listOf(recipientName.trim()))
    val destination = offices.homeOf(recipient.homePostOffice, recipient.homeSettlementName)
      ?: return Outcome.Refused(OpError.REQUEST_REFUSED)

    return quoteTo(origin, recipient.name, destination, goods, gold)
  }

  fun send(
    sender: Customer,
    origin: PostOffices.Office,
    recipientName: String,
    goods: List<Goods>,
    coachOnly: Boolean,
    gold: Long = 0,
    codPrice: Long = 0,
  ): Outcome {
    if (goods.isEmpty() && gold == 0L) return Outcome.Refused(OpError.REQUEST_REFUSED)
    if (goods.any { it.amount <= 0 } || gold < 0) return Outcome.Refused(OpError.REQUEST_REFUSED)
    // A price is due on goods, and the bag holds coin as Int piles.
    if (codPrice < 0 || codPrice > Int.MAX_VALUE || (codPrice > 0 && goods.isEmpty())) {
      return Outcome.Refused(OpError.REQUEST_REFUSED)
    }
    val coinId = commodityItems.coinItemId() ?: return Outcome.Refused(OpError.REQUEST_REFUSED)
    // Gold goes as a note, never as a pile among the goods.
    if (goods.any { it.itemId == coinId }) return Outcome.Refused(OpError.REQUEST_REFUSED)

    val quoted = quote(origin, recipientName, goods, gold)
    if (quoted !is Outcome.Quoted) return quoted
    val quote = quoted.quote
    val recipient = masters.findByName(quote.recipientName) ?: return Outcome.Refused(OpError.REQUEST_REFUSED)
    val destination = offices.homeOf(recipient.homePostOffice, recipient.homeSettlementName)
      ?: return Outcome.Refused(OpError.REQUEST_REFUSED)

    val escrowed = transactions.execute { status ->
      escrow(sender, goods, quote, recipient.id, origin, destination, coachOnly, codPrice, coinId)
        .also { if (it is Escrow.Refused) status.setRollbackOnly() }
    }
    val moved = (escrowed as? Escrow.Moved)?.goods ?: return (escrowed as? Escrow.Refused)?.refusal
      ?: Outcome.Refused(OpError.REQUEST_REFUSED)

    // Past the commit. A live bag that disagrees is corrected by the next login; the database decided.
    moved.forEach { liveBags.take(sender.liveEntityId, it) }
    liveBags.take(sender.liveEntityId, ReservedItem.stack(coinId, quote.total.toInt(), weight = 0))
    world.read {
      reserve.charge(-quote.fee.toDouble(), CoinSource.FREIGHT)
      reserve.charge(-quote.noteFee.toDouble(), CoinSource.POST_NOTE)
    }

    return quoted
  }

  /**
   * Every parcel to [masterId], whether on the road or waiting; [at] decides which may be collected there, and
   * none may when the master is at no post office.
   */
  @Transactional(readOnly = true)
  fun parcelsOf(masterId: Long, at: PostOffices.Office?): List<ParcelView> {
    val now = clock.instant()

    return parcels.findByRecipientMasterIdOrderByLatestArrival(masterId).map { parcel ->
      ParcelView(
        parcelId = parcel.id,
        senderName = parcel.senderName,
        destinationName = officeName(parcel.destinationOffice),
        latestArrival = parcel.latestArrival,
        arrived = parcel.hasArrived(now),
        collectableHere = at != null && parcel.hasArrived(now) && mayCollectAt(at, parcel),
        returning = parcel.returning,
        refusable = parcel.isRefusable,
        codDue = parcel.codDue,
        goods = parcel.container.slots.map { ReservedItem.of(it, it.itemInstance?.itemLevel ?: 0) },
      )
    }
  }

  /**
   * Takes the lines [slotIds] of a parcel, or all of them when empty, as far as [freeWeight] allows. A line that
   * does not fit is passed over, so a lighter one after it may still come. The parcel is gone once it is empty.
   *
   * Cash on delivery is paid before the first line, and goes on to the sender as a post note.
   *
   * @return why not, or null once at least one line is in the bag
   */
  fun collect(customer: Customer, at: PostOffices.Office, parcelId: Long, slotIds: List<Long>, freeWeight: Int): Outcome.Refused? {
    val now = clock.instant()

    val collected = transactions.execute {
      val parcel = parcels.findLockedById(parcelId)?.takeIf { it.recipientMasterId == customer.masterId }
        ?: return@execute Escrow.Refused(Outcome.Refused(OpError.REQUEST_REFUSED))
      if (!parcel.hasArrived(now)) return@execute Escrow.Refused(Outcome.Refused(OpError.PARCEL_NOT_ARRIVED))
      if (!mayCollectAt(at, parcel)) {
        val waitsAt = officeName(parcel.destinationOffice)
        return@execute Escrow.Refused(Outcome.Refused(OpError.PARCEL_NOT_HERE, listOf(waitsAt)))
      }

      val fitting = linesThatFit(parcel.container, slotIds, freeWeight)
      if (fitting.isEmpty()) return@execute Escrow.Refused(Outcome.Refused(OpError.PARCEL_BAG_FULL))
      val paid = payOnDelivery(customer, parcel)
        ?: return@execute Escrow.Refused(Outcome.Refused(OpError.PARCEL_CANNOT_PAY, listOf(parcel.codDue.toString())))

      val goods = inventoryService.moveSlotsFromEscrow(parcel.container, fitting, customer.masterId, customer.playerBestiaId)
      if (parcel.container.slots.isEmpty()) parcels.delete(parcel)
      Escrow.Moved(goods, paid)
    }

    if (collected !is Escrow.Moved) {
      return (collected as? Escrow.Refused)?.refusal ?: Outcome.Refused(OpError.REQUEST_REFUSED)
    }
    liveBags.grant(customer.liveEntityId, collected.goods)
    if (collected.paid > 0) {
      commodityItems.coinItemId()?.let { liveBags.take(customer.liveEntityId, ReservedItem.stack(it, collected.paid.toInt(), 0)) }
      world.read { reserve.charge(-PostNote.fee(collected.paid).toDouble(), CoinSource.POST_NOTE) }
    }

    return null
  }

  /**
   * "Forward here": a parcel waiting at an office the master has left goes on to [at], like any parcel, with a fee
   * and a latest arrival time. Without [confirm] it is only quoted.
   */
  fun forward(customer: Customer, at: PostOffices.Office, parcelId: Long, confirm: Boolean): Outcome {
    val now = clock.instant()
    val coinId = commodityItems.coinItemId() ?: return Outcome.Refused(OpError.REQUEST_REFUSED)

    val forwarded = transactions.execute { status ->
      val parcel = parcels.findLockedById(parcelId)
        ?.takeIf { it.recipientMasterId == customer.masterId && !it.collectAnywhere && it.sackInstanceId == null }
        ?: return@execute Outcome.Refused(OpError.REQUEST_REFUSED)
      if (!parcel.hasArrived(now)) return@execute Outcome.Refused(OpError.PARCEL_NOT_ARRIVED)
      if (isNear(at.settlement, parcel.destinationOffice)) return@execute Outcome.Refused(OpError.REQUEST_REFUSED)

      val quoted = forwardQuote(parcel, at, now)
      if (quoted !is Outcome.Quoted || !confirm) return@execute quoted
      val quote = quoted.quote
      if (!inventoryService.consumeAll(customer.masterId, listOf(coinId to quote.fee.toInt()), customer.playerBestiaId)) {
        status.setRollbackOnly()
        return@execute Outcome.Refused(OpError.PARCEL_CANNOT_AFFORD)
      }

      parcel.originOffice = parcel.destinationOffice
      parcel.destinationOffice = at.settlement
      parcel.latestArrival = quote.latestArrival
      parcel.freightFee = quote.fee
      parcel.announced = false
      quoted
    } ?: Outcome.Refused(OpError.REQUEST_REFUSED)

    if (confirm && forwarded is Outcome.Quoted) {
      liveBags.take(customer.liveEntityId, ReservedItem.stack(coinId, forwarded.quote.fee.toInt(), weight = 0))
      world.read { reserve.charge(-forwarded.quote.fee.toDouble(), CoinSource.FREIGHT) }
    }

    return forwarded
  }

  private fun forwardQuote(parcel: Parcel, to: PostOffices.Office, now: Instant): Outcome {
    val waitingAt = world.read { offices.officeOf(parcel.destinationOffice) }
      ?: return Outcome.Refused(OpError.REQUEST_REFUSED)
    val km = roads.km(waitingAt.settlement, to.settlement) ?: return Outcome.Refused(OpError.REQUEST_REFUSED)
    // What is left of it: a parcel partly collected weighs less than when it was sent.
    val weightUnits = parcel.container.slots.sumOf { it.weight * it.amount }
    val fee = Freight.fee(km, weightUnits, waitingAt.freightFactor)
    val latestArrival = CoachTimetable.latestArrival(waitingAt.level, km, now)

    return Outcome.Quoted(Quote(parcel.senderName, to.name, weightUnits, fee, latestArrival))
  }

  /** The parcel goes back to its sender at no cost, to the sender's home office. */
  fun refuse(customer: Customer, parcelId: Long): Outcome.Refused? {
    return transactions.execute {
      val parcel = parcels.findLockedById(parcelId)
        ?.takeIf { it.recipientMasterId == customer.masterId && it.isRefusable }
        ?: return@execute Outcome.Refused(OpError.REQUEST_REFUSED)
      val sender = masters.findByIdOrNull(parcel.senderMasterId) ?: return@execute Outcome.Refused(OpError.REQUEST_REFUSED)
      sendBack(parcel, sender)
      null
    }
  }

  /**
   * Mail that needs no coach: what an auction house owes a master. [fill] puts the goods into the parcel. Call it
   * inside the transaction that took them from where they were. Mail to a master who was deleted since is lost, so
   * that it does not hold up what the others are owed.
   */
  fun postInstant(recipientMasterId: Long, senderName: String, fill: (ItemContainer) -> Unit) {
    val recipient = masters.findByIdOrNull(recipientMasterId) ?: return loseMailTo(recipientMasterId, fill)
    val home = offices.homeOf(recipient.homePostOffice, recipient.homeSettlementName) ?: 0
    val now = clock.instant()

    val parcel = Parcel(
      senderMasterId = Parcel.FROM_THE_POST,
      senderName = senderName,
      recipientMasterId = recipientMasterId,
      originOffice = home,
      destinationOffice = home,
      weightUnits = 0,
      freightFee = 0,
      coachOnly = true,
      sentAt = now,
      latestArrival = now,
    )
    parcel.collectAnywhere = true
    fill(parcel.container)
    parcels.save(parcel)
  }

  private fun loseMailTo(deletedMasterId: Long, fill: (ItemContainer) -> Unit) {
    val container = ItemContainer(ItemContainer.Type.MAIL)
    fill(container)
    val lostCoins = destroy(container)

    LOG.info { "Mail to the deleted master $deletedMasterId was lost, with $lostCoins coins" }
    afterCommit { returnToReserve(lostCoins) }
  }

  /** @return the coins that were among it */
  private fun destroy(container: ItemContainer): Long {
    val coinId = commodityItems.coinItemId()

    return inventoryService.destroyEscrow(container).filter { it.template.id == coinId }.sumOf { it.amount.toLong() }
  }

  private fun returnToReserve(lostCoins: Long) {
    if (lostCoins > 0) world.read { reserve.charge(-lostCoins.toDouble(), CoinSource.MAIL_LOST) }
  }

  /** Tells each recipient once that a parcel waits for them. */
  @Scheduled(fixedDelay = 60_000L)
  fun announceArrivals() {
    if (!leases.holds(JobLeases.DUE_DATES)) return

    val arrived = parcels.findByAnnouncedFalseAndLatestArrivalLessThanEqual(clock.instant()).map { it.id }

    transactions.executeEach(arrived, ::announce).forEach(events::publishEvent)
  }

  private fun announce(parcelId: Long): ParcelArrivedEvent? {
    val parcel = parcels.findLockedById(parcelId)?.takeIf { it.hasArrived(clock.instant()) } ?: return null
    parcel.announced = true
    val recipient = masters.findByIdOrNull(parcel.recipientMasterId) ?: return null

    return ParcelArrivedEvent(
      recipient.account.id, recipient.id, parcel.id, parcel.senderName, officeName(parcel.destinationOffice)
    )
  }

  /**
   * Mail nobody collects for [KEPT_FOR]: a master's parcel goes back to its sender. What the sender leaves again, and
   * what the post itself sent, is lost.
   */
  @Scheduled(fixedDelay = 60 * 60 * 1000L)
  fun expireUncollected() {
    if (!leases.holds(JobLeases.DUE_DATES)) return

    val due = parcels.findBySackInstanceIdIsNullAndLatestArrivalLessThan(clock.instant().minus(KEPT_FOR)).map { it.id }

    transactions.executeEach(due, ::expire).forEach(::returnToReserve)
  }

  /** @return the coins the parcel held when it was lost, which go back to the reserve */
  private fun expire(parcelId: Long): Long {
    val parcel = parcels.findLockedById(parcelId) ?: return 0
    val sender = parcel.takeIf { it.isRefusable }?.let { masters.findByIdOrNull(it.senderMasterId) }
    if (sender != null) {
      sendBack(parcel, sender)
      return 0
    }

    val lostCoins = destroy(parcel.container)
    parcels.delete(parcel)

    return lostCoins
  }

  private fun quoteTo(
    origin: PostOffices.Office, recipientName: String, destination: Int, goods: List<Goods>, gold: Long,
  ): Outcome {
    val weightUnits = goods.sumOf { it.weight * it.amount }
    if (weightUnits > Freight.MAX_WEIGHT_UNITS) return Outcome.Refused(OpError.PARCEL_TOO_HEAVY)
    // The bag holds coin as Int piles. The gold is checked before the total, which it could overflow.
    if (gold !in 0..Int.MAX_VALUE) return Outcome.Refused(OpError.REQUEST_REFUSED)

    val now = clock.instant()
    if (goods.isEmpty()) {
      // A note alone weighs nothing and goes by pigeon.
      return payable(Quote(recipientName, officeName(destination), 0, 0, now, gold, PostNote.fee(gold)))
    }

    val km = roads.km(origin.settlement, destination) ?: return Outcome.Refused(OpError.REQUEST_REFUSED)
    // A parcel to the office it is handed in at needs no coach.
    val latestArrival = if (origin.settlement == destination) now else CoachTimetable.latestArrival(origin.level, km, now)
    val fee = Freight.fee(km, weightUnits, origin.freightFactor)

    return payable(Quote(recipientName, officeName(destination), weightUnits, fee, latestArrival, gold, PostNote.fee(gold)))
  }

  private fun payable(quote: Quote): Outcome {
    return if (quote.total > Int.MAX_VALUE) Outcome.Refused(OpError.REQUEST_REFUSED) else Outcome.Quoted(quote)
  }

  /**
   * The cash on delivery a recipient owes, taken from its bag and sent on to the parcel's sender as a post note, less
   * the note fee. A sender who is gone is owed nothing.
   *
   * @return what was paid, or null when the bag cannot pay it
   */
  private fun payOnDelivery(recipient: Customer, parcel: Parcel): Long? {
    val recipientId = recipient.masterId
    val price = parcel.codDue
    if (price == 0L) return 0
    val seller = masters.findByIdOrNull(parcel.senderMasterId) ?: return 0
    val coinId = commodityItems.coinItemId() ?: return null
    if (!inventoryService.consumeAll(recipientId, listOf(coinId to price.toInt()), recipient.playerBestiaId)) return null

    parcel.codPaid = true
    val payer = masters.findByIdOrThrow(recipientId)
    val home = offices.homeOf(seller.homePostOffice, seller.homeSettlementName) ?: parcel.originOffice
    val now = clock.instant()
    val note = Parcel(
      senderMasterId = payer.id, senderName = payer.name, recipientMasterId = seller.id, originOffice = home,
      destinationOffice = home, weightUnits = 0, freightFee = 0, coachOnly = true, sentAt = now, latestArrival = now,
    )
    note.goesByPigeon()
    inventoryService.grantInto(note.container, coinId, (price - PostNote.fee(price)).toInt())
    parcels.save(note)

    return price
  }

  /** Goods moving between a bag and a parcel, in one transaction, or why they did not. */
  private sealed interface Escrow {
    data class Moved(val goods: List<ReservedItem>, val paid: Long = 0) : Escrow
    data class Refused(val refusal: Outcome.Refused) : Escrow
  }

  private fun escrow(
    sender: Customer, goods: List<Goods>, quote: Quote, recipientId: Long, origin: PostOffices.Office, destination: Int,
    coachOnly: Boolean, codPrice: Long, coinId: Long,
  ): Escrow {
    val senderId = sender.masterId
    if (!inventoryService.consumeAll(senderId, listOf(coinId to quote.total.toInt()), sender.playerBestiaId)) {
      return Escrow.Refused(Outcome.Refused(OpError.PARCEL_CANNOT_AFFORD))
    }

    val parcel = Parcel(
      senderMasterId = senderId,
      senderName = masters.findByIdOrThrow(senderId).name,
      recipientMasterId = recipientId,
      originOffice = origin.settlement,
      destinationOffice = destination,
      weightUnits = quote.weightUnits,
      freightFee = quote.fee,
      coachOnly = coachOnly,
      sentAt = clock.instant(),
      latestArrival = quote.latestArrival,
    )
    parcel.codPrice = codPrice
    if (goods.isEmpty()) parcel.goesByPigeon()
    if (quote.gold > 0) inventoryService.grantInto(parcel.container, coinId, quote.gold.toInt())
    // A client only offers what its bag holds, so goods that are not there are a hand-made packet.
    val moved = goods.map {
      inventoryService.moveToEscrow(
        senderId, it.itemId, it.uniqueId, it.amount, parcel.container, it.provenance, sender.playerBestiaId,
      )
        ?: return Escrow.Refused(Outcome.Refused(OpError.REQUEST_REFUSED))
    }
    parcels.save(parcel)

    return Escrow.Moved(moved)
  }

  private fun sendBack(parcel: Parcel, sender: Master) {
    val home = offices.homeOf(sender.homePostOffice, sender.homeSettlementName) ?: parcel.originOffice
    val km = roads.km(parcel.destinationOffice, home) ?: 0.0
    val level = world.read { offices.officeOf(parcel.destinationOffice)?.level } ?: 2

    parcel.recipientMasterId = sender.id
    parcel.originOffice = parcel.destinationOffice
    parcel.destinationOffice = home
    parcel.latestArrival = if (parcel.collectAnywhere) clock.instant() else CoachTimetable.latestArrival(level, km, clock.instant())
    parcel.returning = true
    parcel.announced = false
  }

  private fun linesThatFit(container: ItemContainer, asked: List<Long>, freeWeight: Int): List<Long> {
    var room = freeWeight

    return container.slots
      .filter { it.isFree && (asked.isEmpty() || it.id in asked) }
      .sortedBy { it.id }
      .filter { line ->
        val weight = line.weight * line.amount
        (weight <= room).also { fits -> if (fits) room -= weight }
      }
      .map { it.id }
  }

  private fun mayCollectAt(at: PostOffices.Office, parcel: Parcel): Boolean {
    return parcel.collectAnywhere || isNear(at.settlement, parcel.destinationOffice)
  }

  private fun isNear(office: Int, destination: Int): Boolean {
    if (office == destination) return true
    val km = world.read { offices.kmBetween(office, destination) } ?: return false
    return km <= COLLECT_RANGE_KM
  }

  private fun officeName(settlement: Int): String {
    return world.read { offices.officeOf(settlement)?.name }.orEmpty()
  }

  companion object {
    /** How long a parcel waits at its office before it goes back. */
    val KEPT_FOR: Duration = Duration.ofDays(10)

    /** A master collects at the home office or at any office this close to it. */
    const val COLLECT_RANGE_KM = 10.0

    private val LOG = KotlinLogging.logger { }
  }
}
