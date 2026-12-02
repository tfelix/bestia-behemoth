package net.bestia.zone.blackboard.transport

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.zone.account.persistence.MasterRepository
import net.bestia.zone.blackboard.AssignedCommissions
import net.bestia.zone.blackboard.BlackboardConfig
import net.bestia.zone.blackboard.BlackboardRequest
import net.bestia.zone.blackboard.BoardVisit
import net.bestia.zone.blackboard.CommissionKind
import net.bestia.zone.blackboard.RouteDanger
import net.bestia.zone.blackboard.looseCopiesOf
import net.bestia.zone.blackboard.persistence.BlackboardPosting
import net.bestia.zone.blackboard.persistence.BlackboardPostingRepository
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.item.container.InventoryService
import net.bestia.zone.item.container.ReservedItem
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.item.ecs.SpilledProperty
import net.bestia.zone.item.ecs.grantToLive
import net.bestia.zone.item.ecs.takeFromLive
import net.bestia.zone.item.loot.LootItemEntitySpawner
import net.bestia.zone.item.persistence.ItemContainer
import net.bestia.zone.item.persistence.ItemInstanceRepository
import net.bestia.zone.item.persistence.ItemRepository
import net.bestia.zone.item.persistence.findByIdentifierOrThrow
import net.bestia.zone.postal.office.OfficeDeliveries
import net.bestia.zone.postal.office.PostOffices
import net.bestia.zone.quest.ObjectiveKind
import net.bestia.zone.quest.ObjectiveScope
import net.bestia.zone.quest.QuestDraft
import net.bestia.zone.quest.QuestObjective
import net.bestia.zone.quest.QuestOrigin
import net.bestia.zone.quest.QuestService
import net.bestia.zone.text.TextArg
import net.bestia.zone.text.TextRef
import net.bestia.zone.util.EntityId
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Duration

/**
 * Transport commissions: goods packed at a board, carried in a sealed crate, and handed over at a board or the post
 * office of another town. See "Transport" on the questing page of the design docs. Off the tick.
 */
@Service
class TransportCommissions(
  private val assigned: AssignedCommissions,
  private val quests: QuestService,
  private val postings: BlackboardPostingRepository,
  private val cargo: TransportCargo,
  private val routes: RouteDanger,
  private val offices: PostOffices,
  private val inventoryService: InventoryService,
  private val itemRepository: ItemRepository,
  private val itemTemplates: ItemTemplateRegistry,
  private val itemInstances: ItemInstanceRepository,
  private val masterRepository: MasterRepository,
  private val lootItems: LootItemEntitySpawner,
  private val world: WorldView,
  private val config: BlackboardConfig,
  private val transactions: TransactionTemplate,
  private val clock: Clock = Clock.systemUTC(),
) : OfficeDeliveries {

  fun post(visit: BoardVisit, request: BlackboardRequest.PostTransport): OpError? {
    val origin = visit.settlement
    val route = origin?.takeIf { it != request.destination }?.let { routes.between(it, request.destination) }
    if (route == null) {
      LOG.warn { "Master ${visit.masterId} asked for a Transport from $origin to ${request.destination}, which has no road" }
      return OpError.REQUEST_REFUSED
    }
    if (Duration.ofMinutes(request.jobMinutes.toLong()) < route.walkingTime) {
      return OpError.COMMISSION_JOB_TIME_TOO_SHORT
    }
    val goods = world.read { looseCopiesOf(this, visit.masterEntityId, request.itemId) }.takeAmount(request.amount)
      ?: return OpError.BLACKBOARD_NOTHING_TO_HAND_IN

    val weight = goods.sumOf { (pile, take) -> pile.weight * take }
    val heaviness = 1.0 + weight.toDouble() / config.transportHeavyWeight
    // A pile carries no level of its own: it has its template's.
    val cargoLevel = maxOf(goods.maxOf { (pile, _) -> pile.itemLevel }, itemTemplates.baseLevelOf(request.itemId) ?: 1)
    val terms = AssignedCommissions.Terms(
      kind = CommissionKind.TRANSPORT,
      reward = request.reward,
      days = request.days,
      jobTime = Duration.ofMinutes(request.jobMinutes.toLong()),
      subjectLevel = cargoLevel,
      effortSeconds = route.walkingTime.seconds * heaviness,
      draft = draftOf(visit, request, route.dangerLevel),
      origin = origin,
      destination = request.destination,
      cargoLevel = cargoLevel,
    )

    val packed = ArrayList<ReservedItem>()
    val refusal = assigned.post(visit, terms) { posting -> pack(visit.masterId, posting, goods, packed) }
    if (refusal == null) {
      packed.forEach { world.takeFromLive(visit.masterEntityId, it) }
    }

    return refusal
  }

  /** Signing happens where the goods are: the accepter takes the sealed crate with it. */
  fun sign(visit: BoardVisit, questId: Long): OpError? {
    var crate: ReservedItem? = null
    val refusal = assigned.sign(visit, questId) { posting ->
      if (posting.originSettlement == visit.settlement) {
        crate = sealCrate(visit.masterId, posting)
        null
      } else {
        OpError.TRANSPORT_PICK_UP_ELSEWHERE
      }
    }
    crate?.takeIf { refusal == null }?.let { world.grantToLive(visit.masterEntityId, listOf(it)) }

    return refusal
  }

  /** Hands over every crate the master carries for [settlement]. @return how many it delivered */
  fun deliver(masterId: Long, masterEntityId: EntityId, settlement: Int): Int {
    val delivered = transactions.execute {
      postings.findAllByAccepterMasterIdAndDestinationSettlementAndSettledFalse(masterId, settlement)
        .filter { it.kind == CommissionKind.TRANSPORT }
        .mapNotNull { posting -> posting.crateInstanceId?.takeIf { inventoryService.destroyInstance(masterId, it) }?.let { posting to it } }
        .map { (posting, crateId) ->
          posting.crateInstanceId = null
          cargo.handOver(posting, posting.posterMasterId)
          assigned.complete(posting.questId)
          crateId
        }
    }.orEmpty()

    world.modify(masterEntityId) { id -> get(id, Inventory::class)?.let { bag -> delivered.forEach(bag::removeByUniqueId) } }

    return delivered.size
  }

  override fun deliverAt(masterId: Long, masterEntityId: EntityId, settlement: Int) {
    deliver(masterId, masterEntityId, settlement)
  }

  /**
   * The carrier fell: its crate lies where it fell, still sealed. The accepter may take it on again; anybody else
   * who does steals it.
   */
  fun dropCrate(masterId: Long, crateId: Long, fellAt: Vec3L) {
    val fallen = transactions.execute {
      val posting = postings.findLockedByCrateInstanceId(crateId) ?: return@execute null
      val crateItemId = itemRepository.findByIdentifierOrThrow(CRATE).id
      val removed = inventoryService.removeNamedFromOwner(masterId, null, crateItemId, 1, crateId, null) ?: return@execute null
      val ownerAccount = posting.accepterMasterId?.let { masterRepository.findByIdOrNull(it)?.account?.id }

      FallenCrate(crateItemId, removed.instance?.heldWeight, posting.cargoLevel, ownerAccount)
    } ?: return

    world.read {
      val lying = lootItems.spawnLootItem(
        this, itemId = fallen.itemId, amount = 1, pos = fellAt, uniqueId = crateId, heldWeight = fallen.heldWeight,
      )
      add(lying, SpilledProperty(fallen.cargoLevel, ownerAccountId = fallen.ownerAccountId))
    }
  }

  /**
   * Somebody broke a crate open: the goods spill and belong to the issuer, so taking them is stealing. When the
   * accepter did it, it dumped the cargo and gave the job up; when a thief did, the job can no longer be done.
   */
  fun breakOpen(breakerMasterId: Long, crateId: Long, at: Vec3L) {
    val spilled = transactions.execute {
      val posting = postings.findLockedByCrateInstanceId(crateId)?.takeUnless { it.settled } ?: return@execute null
      posting.crateInstanceId = null
      itemInstances.findById(crateId).ifPresent { itemInstances.delete(it) }
      val goods = posting.cargo?.removeAllFree().orEmpty()
      val issuerAccount = masterRepository.findByIdOrNull(posting.posterMasterId)?.account?.id

      if (breakerMasterId == posting.accepterMasterId) quests.abandon(breakerMasterId, posting.questId) else assigned.fail(posting)
      Spill(goods, posting.cargoLevel, issuerAccount)
    } ?: return

    world.read {
      spilled.goods.forEach { item ->
        val lying = lootItems.spawnLootItem(
          this, itemId = item.template.id, amount = item.amount, pos = at, uniqueId = item.instance?.id ?: 0L,
          provenance = item.instance?.provenance ?: item.provenance,
        )
        add(lying, SpilledProperty(spilled.cargoLevel, ownerAccountId = spilled.ownerAccountId))
      }
    }
  }

  private data class FallenCrate(val itemId: Long, val heldWeight: Int?, val cargoLevel: Int, val ownerAccountId: Long?)

  private data class Spill(val goods: List<ItemContainer.DetachedItem>, val cargoLevel: Int, val ownerAccountId: Long?)

  /** Moves the goods out of the poster's bag into the posting. Null, which undoes the posting, when one is missing. */
  private fun pack(
    masterId: Long,
    posting: BlackboardPosting,
    goods: List<Pair<Inventory.Item, Int>>,
    packed: MutableList<ReservedItem>,
  ): BlackboardPosting? {
    val saved = postings.save(posting)
    val crateGoods = requireNotNull(saved.cargo) { "A Transport posting holds its goods" }
    for ((pile, take) in goods) {
      packed += inventoryService.moveToEscrow(masterId, pile.itemId, pile.uniqueId, take, crateGoods, pile.provenance) ?: return null
    }

    return saved
  }

  private fun sealCrate(masterId: Long, posting: BlackboardPosting): ReservedItem {
    val template = itemRepository.findByIdentifierOrThrow(CRATE)
    val crate = inventoryService.mintInstanceForMaster(masterId, template)
    val weight = posting.cargo?.slots?.sumOf { it.weight * it.amount } ?: 0
    crate.heldWeight = weight
    posting.crateInstanceId = crate.id

    return ReservedItem(
      offerSlotId = 0L, itemId = template.id, amount = 1, weight = weight, uniqueId = crate.id, stackable = false,
      durability = 0, maxDurability = 0, slots = 0, upgradeLevel = 0, itemLevel = template.baseLevel,
      rolledStats = emptyList(),
    )
  }

  private fun draftOf(visit: BoardVisit, request: BlackboardRequest.PostTransport, dangerLevel: Int): QuestDraft {
    val town = world.read { offices.officeOf(request.destination)?.name }.orEmpty()
    val args = mapOf(
      "amount" to TextArg.Number(request.amount.toLong()),
      "item" to TextArg.Item(request.itemId),
      "town" to TextArg.Name(town),
    )

    return QuestDraft(
      origin = QuestOrigin.BLACKBOARD,
      title = TextRef(TITLE_KEY, args),
      suggestedLevel = dangerLevel,
      deadline = clock.instant().plus(Duration.ofDays(request.days.toLong())),
      objectives = listOf(
        QuestObjective(ObjectiveKind.CARRY, ObjectiveScope.PERSONAL, 1, itemId = request.itemId, text = TextRef(CARRY_KEY, args)),
      ),
      rewards = emptyList(),
      poster = QuestDraft.Poster(visit.masterId, visit.masterName),
    )
  }

  /** Piles that make up exactly [amount], or null when the bag holds fewer. */
  private fun List<Inventory.Item>.takeAmount(amount: Int): List<Pair<Inventory.Item, Int>>? {
    var left = amount
    val taken = mapNotNull { pile ->
      val take = minOf(left, pile.amount).takeIf { it > 0 } ?: return@mapNotNull null
      left -= take
      pile to take
    }

    return taken.takeIf { left == 0 }
  }

  companion object {
    const val CRATE = "commission_crate"

    private const val TITLE_KEY = "QUEST_TRANSPORT_TITLE"
    private const val CARRY_KEY = "QUEST_TRANSPORT_CARRY"
    private val LOG = KotlinLogging.logger { }
  }
}
