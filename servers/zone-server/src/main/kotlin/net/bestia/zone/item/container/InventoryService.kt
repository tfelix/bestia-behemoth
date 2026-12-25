package net.bestia.zone.item.container

import net.bestia.zone.gamelog.GameLog
import net.bestia.zone.item.container.ItemMovements.Goods
import net.bestia.zone.item.stat.ItemStatCatalog
import net.bestia.zone.item.stat.ItemRoll
import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.item.ItemProvenance
import net.bestia.zone.item.PlayerItemIds
import net.bestia.zone.item.persistence.Item
import net.bestia.zone.item.ItemNotFoundException
import net.bestia.zone.item.persistence.ItemRepository
import net.bestia.zone.item.equip.EquipmentSlot
import net.bestia.zone.item.essence.Essence
import net.bestia.zone.item.persistence.findByIdentifierOrThrow
import net.bestia.zone.item.persistence.ItemInstance
import net.bestia.zone.item.persistence.ItemInstanceRepository
import net.bestia.zone.item.persistence.findByIdOrThrow
import net.bestia.zone.util.PlayerBestiaId
import org.springframework.beans.factory.ObjectProvider
import org.springframework.context.ApplicationEventPublisher
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import net.bestia.zone.item.persistence.ItemContainer
import net.bestia.zone.item.persistence.ContainerSlot
import java.time.Instant
import net.bestia.zone.item.enchant.ActiveItemEnchantment

/**
 * The single durable-inventory entry point. Adds/removes items on an owner's [ItemContainer] and
 * owns the rule for when a plain stackable pile vs. a unique [ItemInstance] is created - callers
 * (message handlers, ECS systems, seeding) never touch [net.bestia.zone.item.persistence.ContainerSlot]/[ItemInstance] directly.
 *
 * Deliberately has no dependency on the ECS world: callers that also need the live ECS `Inventory`
 * component updated go through [net.bestia.zone.item.ecs.ObtainItemIntent] instead, which mutates
 * the ECS side on the tick thread and hands the DB write here off to
 * [net.bestia.zone.persistence.AsyncJobExecutor]. This class does not check carry weight or item
 * count limits - the caller/service is responsible for that.
 */
@Service
class InventoryService(
  private val owners: ContainerOwners,
  private val itemRepository: ItemRepository,
  private val itemInstanceRepository: ItemInstanceRepository,
  private val itemStats: ItemStatCatalog,
  // A provider, because some slices that keep such rows sit above `item` and use this service themselves.
  private val dependents: ObjectProvider<ItemInstanceDependents>,
  events: ApplicationEventPublisher,
  gameLog: GameLog = GameLog.SILENT,
) {
  private val movements = ItemMovements(gameLog, events)

  /**
   * Adds an item directly to a master's container (e.g. during DB seeding). Does not touch any ECS
   * inventory component.
   *
   * Takes the id rather than a `Master`: a caller may reuse one instance across several of these
   * calls, each its own transaction. Since `save()` on an already-persisted entity goes through
   * `merge()` - which returns a new managed copy rather than updating the argument in place - a
   * reused, once-already-saved instance would still show its previously-added slots with `id == 0`,
   * and cascading persist would re-insert them as new rows on every subsequent call.
   */
  @Transactional
  fun addItem(masterId: Long, itemIdentifier: String, amount: Int) {
    val master = owners.lockedMaster(masterId)
    val item = itemRepository.findByIdentifierOrThrow(itemIdentifier)
    val granted = grant(master.container, item, amount, uniqueId = 0L)
    owners.save(master)
    movements.gained(masterId, granted.goods)
  }

  /**
   * Grants items to a master's own container and saves immediately. Used for critical item
   * transactions (e.g. looting) where the corresponding ECS/ground entity has already been removed
   * first to avoid duplication. Pass [uniqueId] != 0 to re-attach an existing instance that was
   * lying on the ground; pass 0 for a fresh grant, and whether it becomes a stack or a new instance
   * is decided from the item template. [freshInstanceIds] are the ids the live inventory already shows for
   * the new copies; without them the copies get new ids here.
   */
  @Transactional
  fun grantToMaster(
    masterId: Long,
    itemId: Long,
    amount: Int,
    uniqueId: Long = 0L,
    roll: ItemRoll? = null,
    provenance: ItemProvenance? = null,
    freshInstanceIds: List<Long> = emptyList()
  ) {
    grantToOwner(masterId, null, itemId, amount, uniqueId, roll, provenance, freshInstanceIds)
  }

  /**
   * [grantToMaster] for whichever entity holds the item: the master when [playerBestiaId] is null. Answers the
   * instance [uniqueId] names when one was re-attached, so the caller can show its real wear.
   */
  @Transactional
  fun grantToOwner(
    masterId: Long,
    playerBestiaId: PlayerBestiaId?,
    itemId: Long,
    amount: Int,
    uniqueId: Long = 0L,
    roll: ItemRoll? = null,
    provenance: ItemProvenance? = null,
    freshInstanceIds: List<Long> = emptyList()
  ): ItemInstance? {
    val granted = withOwnerContainer(masterId, playerBestiaId) { container ->
      val item = itemRepository.findByIdOrNull(itemId) ?: throw ItemNotFoundException(itemId.toString())
      grant(container, item, amount, uniqueId, roll, provenance, freshInstanceIds)
    }
    movements.gained(masterId, granted.goods)

    return granted.reattached
  }

  /** The enchantments still on the copy [instanceId]. A detached instance cannot read its lazy rows itself. */
  @Transactional(readOnly = true)
  fun enchantmentsOf(instanceId: Long, now: Instant): List<ActiveItemEnchantment> {
    return itemInstanceRepository.findByIdOrNull(instanceId)?.enchantments(now).orEmpty()
  }

  /**
   * Mints a fresh instance of [item] into a master's container and answers it.
   *
   * [grantToMaster] cannot serve here because it returns nothing, and the caller that needs this needs the
   * instance itself: a chart is a row that *references* its item instance, so the id has to come back out of
   * the grant rather than be looked up afterwards - a lookup would have to guess which of several identical
   * instances was the new one.
   *
   * Always an instance, never a stack, whatever the template says about stacking: an item something else hangs
   * per-instance state off has to have an instance to hang it off.
   */
  @Transactional
  fun mintInstanceForMaster(masterId: Long, item: Item): ItemInstance {
    return mintInstanceForOwner(masterId, null, item)
  }

  /** A new copy of [item] in the bag of the master or, with [playerBestiaId], one of its bestias. */
  @Transactional
  fun mintInstanceForOwner(masterId: Long, playerBestiaId: PlayerBestiaId?, item: Item): ItemInstance {
    val instance = itemInstanceRepository.save(ItemInstance(item = item))
    withOwnerContainer(masterId, playerBestiaId) { it.addInstance(instance) }
    movements.gained(masterId, listOf(Goods(item.id, 1, instance.id)))

    return instance
  }

  /** A pile or copy of one item, free to give away, as the database holds it. */
  data class FreePile(val uniqueId: Long, val amount: Int, val weight: Int, val itemLevel: Int, val provenance: ItemProvenance?)

  /** The free piles of [itemId] in the bag of the master or one of its bestias: not worn, not promised. */
  @Transactional
  fun freePilesOf(masterId: Long, playerBestiaId: PlayerBestiaId?, itemId: Long): List<FreePile> {
    return withOwnerContainer(masterId, playerBestiaId) { container ->
      container.slots.filter { it.isFree && it.template.id == itemId }.map { slot ->
        FreePile(slot.uniqueId, slot.amount, slot.weight, slot.itemInstance?.itemLevel ?: slot.template.baseLevel, slot.heldProvenance)
      }
    }
  }

  /**
   * Removes one item (identified by its template id) from a master's container, preferring a unique
   * instance so its identity is preserved for whatever happens next (e.g. dropping it to the
   * ground). The removal must be durable before the caller mutates the in-memory/ECS state, to
   * avoid item duplication on a crash. The returned instance - if any - is intentionally kept alive
   * in the DB, just detached from the container. Returns null if the item was not present.
   *
   * [uniqueId] pins the choice to one copy when the caller knows which one it means; see
   * [ItemContainer.removeOne].
   */
  @Transactional
  fun removeOneFromMaster(
    masterId: Long,
    itemId: Long,
    amount: Int,
    uniqueId: Long = 0L
  ): ItemContainer.RemovedItem? {
    return removeOneFromOwner(masterId, null, itemId, amount, uniqueId)
  }

  /** [removeOneFromMaster] for whichever entity holds the item: the master when [playerBestiaId] is null. */
  @Transactional
  fun removeOneFromOwner(
    masterId: Long,
    playerBestiaId: PlayerBestiaId?,
    itemId: Long,
    amount: Int,
    uniqueId: Long = 0L
  ): ItemContainer.RemovedItem? {
    return withOwnerContainer(masterId, playerBestiaId) { container -> container.removeOne(itemId, amount, uniqueId) }
      ?.also { logRemoved(masterId, itemId, amount, it) }
  }

  private fun logRemoved(masterId: Long, itemId: Long, amount: Int, removed: ItemContainer.RemovedItem) {
    val instance = removed.instance
    movements.lost(masterId, listOf(if (instance == null) Goods(itemId, amount) else Goods(itemId, 1, instance.id)))
  }

  /**
   * Removes what the player named in their live inventory: the instance [uniqueId], or [amount] off the pile of
   * [itemId] made by [provenance]. See [ItemContainer.removeNamed].
   */
  @Transactional
  fun removeNamedFromOwner(
    masterId: Long,
    playerBestiaId: PlayerBestiaId?,
    itemId: Long,
    amount: Int,
    uniqueId: Long,
    provenance: ItemProvenance?
  ): ItemContainer.RemovedItem? {
    return withOwnerContainer(masterId, playerBestiaId) { it.removeNamed(itemId, amount, uniqueId, provenance) }
      ?.also { logRemoved(masterId, itemId, amount, it) }
  }

  /**
   * Takes every one of [piles] off the owner's container, or nothing at all: what a discovery attempt spends. Each
   * pile is named by its item and maker, as the live inventory showed it to the player.
   */
  @Transactional
  fun takeNamedPiles(masterId: Long, playerBestiaId: PlayerBestiaId?, piles: List<NamedPile>): Boolean {
    return withOwnerContainer(masterId, playerBestiaId) { container ->
      val held = piles.all { container.pileAmount(it.itemId, it.provenance) >= it.amount }
      if (held) {
        piles.forEach { container.removeNamed(it.itemId, it.amount, uniqueId = 0L, provenance = it.provenance) }
        movements.lost(masterId, piles.map { Goods(it.itemId, it.amount) })
      }
      held
    }
  }

  data class NamedPile(val itemId: Long, val provenance: ItemProvenance?, val amount: Int)

  /** Empties an owner's bag of everything not worn or promised, and answers what left. See [ItemContainer.removeAllFree]. */
  @Transactional
  fun removeAllFreeFromOwner(masterId: Long, playerBestiaId: PlayerBestiaId?): List<ItemContainer.DetachedItem> {
    val removed = withOwnerContainer(masterId, playerBestiaId) { container -> container.removeAllFree() }
    movements.lost(masterId, removed.map(Goods::of))

    return removed
  }

  /**
   * Durably marks an item as worn in [slot] by the given owner - a master when
   * [playerBestiaId] is null, otherwise that player bestia. The ECS
   * [net.bestia.zone.item.ecs.Equipment] component has already been mutated by the caller on the
   * tick thread; this is the write-behind half, so a mismatch here (item gone, slot taken) only
   * means the change does not survive a restart, it never corrupts live state.
   */
  @Transactional
  fun equip(
    masterId: Long,
    playerBestiaId: PlayerBestiaId?,
    itemId: Long,
    uniqueId: Long,
    slot: EquipmentSlot
  ): Boolean {
    return withOwnerContainer(masterId, playerBestiaId) { it.equip(itemId, uniqueId, slot) }
  }

  /**
   * [equip] for stackable gear: one copy leaves the pile as the instance [instanceId], the id the live
   * inventory already shows for it. See [ItemContainer.equipFromPile].
   */
  @Transactional
  fun equipFromPile(
    masterId: Long,
    playerBestiaId: PlayerBestiaId?,
    itemId: Long,
    provenance: ItemProvenance?,
    instanceId: Long,
    slot: EquipmentSlot
  ): Boolean {
    val item = itemRepository.findByIdOrNull(itemId) ?: throw ItemNotFoundException(itemId.toString())

    return withOwnerContainer(masterId, playerBestiaId) { container ->
      container.equipFromPile(item, provenance, slot) {
        itemInstanceRepository.save(ItemInstance(item = item, provenance = provenance, id = instanceId))
      }
    }
  }

  /**
   * Takes off what is worn in [slot]. A copy of stackable gear that is still unused goes back into its pile, so
   * a torch carried through a day does not stay a loose copy. `EquipmentChanges.takeOff` folds the live bag the
   * same way.
   */
  @Transactional
  fun unequip(masterId: Long, playerBestiaId: PlayerBestiaId?, slot: EquipmentSlot): Boolean {
    var folded: ItemInstance? = null
    val takenOff = withOwnerContainer(masterId, playerBestiaId) { container ->
      val taken = container.unequip(slot) ?: return@withOwnerContainer false
      folded = foldBackIntoPile(container, taken)
      true
    }
    // After the container is saved, so the row is no longer referenced when it goes.
    folded?.let { itemInstanceRepository.delete(it) }

    return takenOff
  }

  /** Answers the instance that went back into its pile, which the caller deletes, or null when it stays a copy. */
  private fun foldBackIntoPile(container: ItemContainer, taken: ContainerSlot): ItemInstance? {
    val instance = taken.itemInstance?.takeIf { taken.template.stackable && it.isUnused } ?: return null

    container.takeInstance(instance.id)
    container.addStackable(taken.template, 1, instance.provenance)

    return instance
  }

  /**
   * Saves the wear a worn copy has burnt down to. A plain update of one column: it touches no container, and the
   * caller's job key orders it after the equip that made the copy.
   */
  @Transactional
  fun setQuiver(masterId: Long, playerBestiaId: PlayerBestiaId?, itemIds: List<Long>) {
    withOwnerContainer(masterId, playerBestiaId) { container -> container.setQuiver(itemIds) }
  }

  @Transactional
  fun recordWear(uniqueId: Long, durability: Int) {
    itemInstanceRepository.updateDurability(uniqueId, durability)
  }

  /** Takes what is worn in [slot] off and deletes it, like a light that burnt out. */
  @Transactional
  fun destroyWorn(masterId: Long, playerBestiaId: PlayerBestiaId?, slot: EquipmentSlot): Boolean {
    val burnt = withOwnerContainer(masterId, playerBestiaId) { container ->
      container.unequip(slot)?.uniqueId?.let { container.takeInstance(it) }
    } ?: return false

    dependents.forEach { it.deleteFor(listOf(burnt.id)) }
    itemInstanceRepository.delete(burnt)
    movements.lost(masterId, listOf(Goods(burnt.item.id, 1, burnt.id)), note = DESTROYED)

    return true
  }

  /**
   * Makes [amount] of [itemId] inside [container], such as a parcel the post is about to send. Call it inside the
   * transaction that saves the container.
   *
   * @param freshId names the one new copy up front, for a caller that keeps a row about it, such as a relic
   */
  fun grantInto(
    container: ItemContainer,
    itemId: Long,
    amount: Int,
    roll: ItemRoll? = null,
    provenance: ItemProvenance? = null,
    freshId: Long = 0L,
  ) {
    val item = itemRepository.findByIdOrNull(itemId) ?: throw ItemNotFoundException(itemId.toString())
    val freshInstanceIds = listOfNotNull(freshId.takeIf { it != 0L })
    grant(container, item, amount, uniqueId = 0L, roll = roll, provenance = provenance, freshInstanceIds = freshInstanceIds)
  }

  /**
   * Takes every stack in [inputs] off a master's container (or its bestia's, when [playerBestiaId] is set) in one
   * transaction, or nothing at all.
   *
   * All-or-nothing is the point: a craft that consumed two of its three materials and then found the
   * third missing would have eaten them for no result and no message. The check and the removals share a
   * transaction, so a concurrent drop can only land before or after, never between them.
   *
   * @return false, having changed nothing, when any input is not held in full
   */
  @Transactional
  fun consumeAll(masterId: Long, inputs: List<Pair<Long, Int>>, playerBestiaId: PlayerBestiaId? = null): Boolean {
    if (inputs.isEmpty()) return true

    // Summed per item first, so a recipe naming the same material twice is checked against the total
    // rather than against whichever line happened to be looked at last.
    val required = inputs.groupBy({ it.first }, { it.second }).mapValues { (_, amounts) -> amounts.sum() }

    return withOwnerContainer(masterId, playerBestiaId) { container ->
      if (!holdsAll(container, required)) return@withOwnerContainer false

      removeAll(masterId, container, required)
      movements.lost(masterId, required.map { (itemId, amount) -> Goods(itemId, amount) })
      true
    }
  }

  /**
   * Takes [give] off a master's container and puts [receive] into it, item id and amount each, in one transaction:
   * a trade with somebody who has no container of their own, such as a town.
   *
   * @return what arrived, for the live bag, or null when [give] is not held in full and nothing changed
   */
  @Transactional
  fun exchange(masterId: Long, give: List<Pair<Long, Int>>, receive: List<Pair<Long, Int>>): List<ReservedItem>? {
    val owed = give.groupBy({ it.first }, { it.second }).mapValues { (_, amounts) -> amounts.sum() }

    return withOwnerContainer(masterId, playerBestiaId = null) { container ->
      if (!holdsAll(container, owed)) return@withOwnerContainer null

      removeAll(masterId, container, owed)
      movements.lost(masterId, owed.map { (itemId, amount) -> Goods(itemId, amount) })

      val granted = receive.map { (itemId, amount) ->
        val item = itemRepository.findByIdOrNull(itemId) ?: throw ItemNotFoundException(itemId.toString())
        grant(container, item, amount, uniqueId = 0L)
      }
      movements.gained(masterId, granted.flatMap { it.goods })
      granted.flatMap { it.fresh }.map { arrivedAs(slotId = 0L, it) }
    }
  }

  /** Adds stacks of [items] (item id -> amount) to [holder]'s container. False when the holder is gone. */
  @Transactional
  fun grantStacksTo(masterId: Long, holder: ItemHolder, items: Map<Long, Int>): Boolean {
    val owner = lock(masterId, holder) ?: return false
    val granted = items.flatMap { (itemId, amount) ->
      val item = itemRepository.findByIdOrNull(itemId) ?: throw ItemNotFoundException(itemId.toString())
      grant(owner.container, item, amount, uniqueId = 0L).goods
    }
    owners.save(owner)
    movements.gained(masterId, granted, note = "into $holder")
    return true
  }

  /**
   * [consumeAll] across several of a master's own holders, item id -> amount for each, in one transaction: a
   * station's queue paid from the master's bag and the chest next to it.
   *
   * @return false, having changed nothing, when any holder is not the master's or does not hold its share in full
   */
  @Transactional
  fun consumeAllFrom(masterId: Long, inputs: Map<ItemHolder, Map<Long, Int>>): Boolean {
    val locked = inputs.keys.sortedWith(LOCK_ORDER).associateWith { holder -> lock(masterId, holder) ?: return false }
    if (inputs.any { (holder, required) -> !holdsAll(locked.getValue(holder).container, required) }) return false

    inputs.forEach { (holder, required) ->
      removeAll(masterId, locked.getValue(holder).container, required)
      movements.lost(masterId, required.map { (itemId, amount) -> Goods(itemId, amount) }, note = "from $holder")
    }
    locked.values.forEach(owners::save)
    return true
  }

  private fun holdsAll(container: ItemContainer, required: Map<Long, Int>): Boolean {
    return required.all { (itemId, amount) -> container.hasItem(itemId, amount) }
  }

  private fun removeAll(masterId: Long, container: ItemContainer, required: Map<Long, Int>) {
    required.forEach { (itemId, amount) ->
      if (!container.removeStackable(itemId, amount)) {
        // Reached only if an input is held solely as instance slots, which `hasItem` counts and
        // `removeStackable` will not touch. Rolling back is the honest answer: the alternative is
        // consuming part of the recipe.
        throw IllegalStateException(
          "Master $masterId holds item $itemId only as unique instances; recipe inputs must be stackable"
        )
      }
    }
  }

  /** How much of [itemId] the master's or one of its bestias' bag holds free to spend. */
  @Transactional
  fun freeAmount(masterId: Long, playerBestiaId: PlayerBestiaId?, itemId: Long): Int {
    return withOwnerContainer(masterId, playerBestiaId) { it.freeAmount(itemId) }
  }

  /**
   * Reads the [ItemInstance] a master is holding under [uniqueId], or null when they are not holding it -
   * which includes holding it *worn* or promised to a trade, because every craft that changes an item
   * refuses both.
   *
   * Refusing worn gear is the same rule the container applies to dropping and consuming: you cannot alter
   * what you are wearing without taking it off. It also keeps a resolving craft from having to reach into
   * the `Equipment` component, whose entries are immutable snapshots.
   */
  @Transactional(readOnly = true)
  fun heldInstance(masterId: Long, uniqueId: Long, playerBestiaId: PlayerBestiaId? = null): ItemInstance? {
    if (uniqueId == 0L) return null

    val container = if (playerBestiaId == null) {
      owners.lockedMaster(masterId).container
    } else {
      owners.lockedPlayerBestia(playerBestiaId).container
    }

    return container.slots
      .firstOrNull { it.uniqueId == uniqueId && it.isFree }
      ?.itemInstance
  }

  /**
   * Applies [change] to a held, not-worn instance and saves it.
   *
   * The instance is re-read inside the transaction rather than taking one handed in by the caller: a
   * craft resolves a tick or more after it was validated, and the row may have moved on.
   *
   * @return the mutated instance, or null when it is no longer held
   */
  @Transactional
  fun updateInstance(
    masterId: Long,
    uniqueId: Long,
    playerBestiaId: PlayerBestiaId? = null,
    change: (ItemInstance) -> Unit
  ): ItemInstance? {
    val instance = heldInstance(masterId, uniqueId, playerBestiaId) ?: return null

    change(instance)

    return itemInstanceRepository.save(instance)
  }

  /**
   * Puts [essence] into the next free socket of a held or worn instance. Unlike a craft, it may change worn gear:
   * the caller works the wearer's stats out again.
   *
   * @return false when the instance is neither held nor worn
   */
  @Transactional
  fun socket(masterId: Long, uniqueId: Long, playerBestiaId: PlayerBestiaId?, essence: Essence): Boolean {
    val instance = withOwnerContainer(masterId, playerBestiaId) { container ->
      container.slots.firstOrNull { it.uniqueId == uniqueId && !it.isReserved }?.itemInstance
    } ?: return false

    instance.socket(essence)
    itemInstanceRepository.save(instance)

    return true
  }

  /**
   * Restores the full durability of a held or worn instance, as a repair kit does wherever its owner stands.
   *
   * @return false when the instance is neither held nor worn
   */
  @Transactional
  fun repair(masterId: Long, uniqueId: Long, playerBestiaId: PlayerBestiaId?): Boolean {
    val instance = withOwnerContainer(masterId, playerBestiaId) { container ->
      container.slots.firstOrNull { it.uniqueId == uniqueId && !it.isReserved }?.itemInstance
    } ?: return false

    instance.repair(instance.maxDurability)
    itemInstanceRepository.save(instance)

    return true
  }

  /**
   * Destroys a held, not-worn instance outright - what a failed rune-slot cut or a recycling does to the item.
   *
   * Deletes the row rather than only detaching it, which is the opposite of every other removal path here
   * (see [removeOneFromMaster], whose whole point is keeping the instance alive in transit). Nothing is
   * in transit: the item is gone.
   *
   * @return false when the instance was not held
   */
  @Transactional
  fun destroyInstance(masterId: Long, uniqueId: Long, playerBestiaId: PlayerBestiaId? = null): Boolean {
    val taken = withOwnerContainer(masterId, playerBestiaId) { it.takeInstance(uniqueId) } ?: return false

    dependents.forEach { it.deleteFor(listOf(taken.id)) }
    itemInstanceRepository.delete(taken)
    movements.lost(masterId, listOf(Goods(taken.item.id, 1, taken.id)), note = DESTROYED)

    return true
  }

  /**
   * Promises an item to an open trade: it stays on the owner's container but stops being reachable by every
   * other path, so it can no longer be dropped, eaten or spent on a craft while it sits in the trade window.
   *
   * Must be durable before the caller mirrors the removal into the live ECS inventory, for the reason
   * [removeOneFromMaster] gives: the database decides which physical item left, and doing it the other way
   * round duplicates the item on a crash.
   *
   * [uniqueId] names the exact instance. It may legitimately be 0 for an instance item obtained this session
   * whose row was minted after the live inventory copy was made, in which case any free copy of the template
   * is taken instead - the same fallback [ItemContainer.equip] makes.
   *
   * Flushes, because the caller needs the id of the slot to name this offer line on the wire, and a deferred
   * insert would hand back 0.
   *
   * The id is read back off what `save` returned rather than off the instance that was mutated: `save` goes
   * through `merge()`, which may answer with a managed copy, and it is that copy the generated id lands on -
   * the same trap [addItem] documents. The new line is the one reserved for this trade that was not reserved
   * for it a moment ago, which identifies it whether a slot was split off or an existing one merely marked.
   *
   * @return what was promised, or null when it is not freely held in that quantity
   */
  @Transactional
  fun reserveForTrade(
    masterId: Long,
    tradeId: Long,
    itemId: Long,
    uniqueId: Long,
    amount: Int,
    provenance: ItemProvenance? = null
  ): ReservedItem? {
    require(amount > 0) { "amount > 0 required, was $amount" }

    val master = owners.lockedMaster(masterId)
    val item = itemRepository.findByIdOrNull(itemId) ?: return null

    val alreadyOffered = master.container.reservedSlots(tradeId).map { it.id }.toSet()

    when {
      uniqueId != 0L -> master.container.reserveInstance(uniqueId, tradeId)
      !item.stackable -> master.container.reserveAnyInstance(itemId, tradeId)
      else -> master.container.reserveStackable(itemId, amount, tradeId, provenance)
    } ?: return null

    val saved = owners.saveAndFlush(master)

    val persisted = saved.container.reservedSlots(tradeId).firstOrNull { it.id !in alreadyOffered }
    if (persisted == null) {
      LOG.warn { "Trade $tradeId: reservation of item $itemId for master $masterId did not survive the flush" }
      return null
    }

    return ReservedItem.of(persisted, itemStats.itemLevelOf(persisted))
  }

  /**
   * Gives one promised line back to its owner.
   *
   * @return what came back, so the caller can put it into the live inventory, or null when the line is not
   *   promised to this trade any more
   */
  @Transactional
  fun releaseTradeReservation(masterId: Long, tradeId: Long, offerSlotId: Long): ReservedItem? {
    val master = owners.lockedMaster(masterId)
    val slot = master.container.slots
      .firstOrNull { it.id == offerSlotId && it.reservedByTradeId == tradeId }
      ?: return null

    // Read the line before releasing it: releasing may merge the stack away, and the merged-into slot is a
    // different row carrying a different amount.
    val released = ReservedItem.of(slot, itemStats.itemLevelOf(slot))

    master.container.releaseReservation(offerSlotId, tradeId)
    owners.save(master)

    return released
  }

  /**
   * Gives everything one master promised to [tradeId] back, for a trade that ended without an exchange.
   *
   * Answers what came back rather than nothing, because the live inventory has to be put back together too
   * and only this transaction knows what was in there.
   */
  @Transactional
  fun releaseAllTradeReservations(masterId: Long, tradeId: Long): List<ReservedItem> {
    val master = owners.lockedMaster(masterId)
    val released = master.container.reservedSlots(tradeId).map { ReservedItem.of(it, itemStats.itemLevelOf(it)) }

    if (released.isEmpty()) {
      return emptyList()
    }

    master.container.releaseAllReservations(tradeId)
    owners.save(master)

    return released
  }

  /**
   * **The atomic point of a trade.** Moves everything each side promised to the other, in one transaction, or
   * moves nothing at all.
   *
   * All-or-nothing for the same reason [consumeAll] is, only with more at stake: a half-completed exchange
   * would take one player's goods and hand back nothing. The verification and both moves share a transaction,
   * so a concurrent drop or craft can only land before or after, never between them.
   *
   * The reserved slots are re-read here and checked against what the trade session recorded rather than
   * trusted from the caller: settlement happens a message or two after the offers were made. A mismatch
   * throws, which is what rolls the whole thing back.
   *
   * [ItemInstance] rows are moved, not recreated, so a well-forged sword changes hands complete - with its
   * wear, its rune slots, its upgrade level and the master who made it.
   */
  @Transactional
  fun settleTrade(
    tradeId: Long,
    masterAId: Long,
    masterBId: Long,
    expectedA: Set<Long>,
    expectedB: Set<Long>,
  ): Settlement {
    require(masterAId != masterBId) { "A master cannot trade with themselves (master $masterAId)" }

    // Locked in id order, like every other multi-master write, so two settlements cannot deadlock.
    val (masterA, masterB) = if (masterAId < masterBId) {
      owners.lockedMaster(masterAId).let { a -> a to owners.lockedMaster(masterBId) }
    } else {
      owners.lockedMaster(masterBId).let { b -> owners.lockedMaster(masterAId) to b }
    }

    val heldA = masterA.container.reservedSlots(tradeId).map { it.id }.toSet()
    val heldB = masterB.container.reservedSlots(tradeId).map { it.id }.toSet()

    if (heldA != expectedA || heldB != expectedB) {
      throw TradeSettlementFailedException(
        tradeId,
        "reserved slots moved: master $masterAId holds $heldA (expected $expectedA), " +
                "master $masterBId holds $heldB (expected $expectedB)"
      )
    }

    val toB = move(tradeId, expectedA, from = masterA.container, to = masterB.container)
    val toA = move(tradeId, expectedB, from = masterB.container, to = masterA.container)

    owners.save(masterA)
    owners.save(masterB)
    logHandedOver(tradeId, giver = masterAId, receiver = masterBId, goods = toB.map(Goods::of))
    logHandedOver(tradeId, giver = masterBId, receiver = masterAId, goods = toA.map(Goods::of))

    return Settlement(toMasterA = toA, toMasterB = toB)
  }

  private fun logHandedOver(tradeId: Long, giver: Long, receiver: Long, goods: List<Goods>) {
    movements.lost(giver, goods, to = receiver, note = "trade $tradeId")
    movements.gained(receiver, goods, from = giver, note = "trade $tradeId")
  }

  /**
   * Moves goods out of a master's inventory into [escrow], a container no player holds - an auction listing's.
   *
   * Reserves first so a partial stack splits by the same rules a trade offer does, then detaches the
   * reservation within this transaction; the marker never reaches the database.
   *
   * @return what moved, or null when it is not freely held in that quantity
   */
  @Transactional
  fun moveToEscrow(
    masterId: Long,
    itemId: Long,
    uniqueId: Long,
    amount: Int,
    escrow: ItemContainer,
    provenance: ItemProvenance? = null,
    playerBestiaId: PlayerBestiaId? = null,
  ): ReservedItem? {
    require(amount > 0) { "amount > 0 required, was $amount" }

    return withOwnerContainer(masterId, playerBestiaId) { container ->
      val reserved = reserveInTransaction(container, itemId, uniqueId, amount, provenance) ?: return@withOwnerContainer null
      move(IN_TX_MARKER, setOf(reserved.id), from = container, to = escrow).single()
    }?.also { movements.lost(masterId, listOf(Goods.of(it)), note = "into ${escrow.type} ${escrow.id}") }
  }

  /**
   * Hands goods from one of a master's own holders to another: its own bag, a bestia's, or a chest it built.
   *
   * One transaction holds both containers, so the goods are in exactly one of them whenever anybody looks. Both
   * rows are locked in a fixed order - the master first, then the bestias by id, then the chests - and a bestia
   * or a chest that is not [masterId]'s own is refused here too, not only on the tick. An instance moves as the
   * same row, keeping its wear and its maker; a pile keeps its maker and so lands apart from another maker's.
   *
   * @return what arrived, for the receiver's live inventory, or null when the giver does not freely hold it
   */
  @Transactional
  fun transferBetweenOwners(
    masterId: Long,
    from: ItemHolder,
    to: ItemHolder,
    itemId: Long,
    uniqueId: Long,
    amount: Int,
    provenance: ItemProvenance? = null,
  ): ReservedItem? {
    require(amount > 0) { "amount > 0 required, was $amount" }
    require(from != to) { "Giver and receiver are the same ($from of master $masterId)" }

    val locked = listOf(from, to).sortedWith(LOCK_ORDER).associateWith { holder ->
      lock(masterId, holder) ?: run {
        LOG.warn { "$holder is not master $masterId's own; nothing is transferred" }
        return null
      }
    }
    val giver = locked.getValue(from)
    val receiver = locked.getValue(to)

    val reserved = reserveInTransaction(giver.container, itemId, uniqueId, amount, provenance) ?: return null
    val moved = move(IN_TX_MARKER, setOf(reserved.id), from = giver.container, to = receiver.container).single()

    owners.save(giver)
    owners.save(receiver)
    logBetweenOwnHolders(masterId, from, to, Goods.of(moved))

    return moved
  }

  /** From a storage counts as gained and into one as lost: others may reach a chest or a guild's storage too. */
  private fun logBetweenOwnHolders(masterId: Long, from: ItemHolder, to: ItemHolder, goods: Goods) {
    if (from.isStorage) movements.gained(masterId, listOf(goods), note = "from $from")
    if (to.isStorage) movements.lost(masterId, listOf(goods), note = "into $to")
    if (!from.isStorage && !to.isStorage) movements.movedBetweenBags(masterId, goods)
  }

  private val ItemHolder.isStorage: Boolean
    get() {
      return this is ItemHolder.Chest || this is ItemHolder.GuildStorage
    }

  private fun lock(masterId: Long, holder: ItemHolder): ContainerOwner? {
    return when (holder) {
      ItemHolder.Master -> owners.lockedMaster(masterId)
      is ItemHolder.Bestia -> owners.lockedPlayerBestiaOf(masterId, holder.playerBestiaId)
      is ItemHolder.Chest -> owners.lockedChestOf(masterId, holder.structureId)
      is ItemHolder.GuildStorage -> owners.lockedGuildStorage(holder.guildId)
    }
  }

  /**
   * Splits what is to be moved off into a slot of its own, marked for this transaction only: the caller detaches
   * it before the commit, so the marker never reaches the database.
   */
  private fun reserveInTransaction(
    container: ItemContainer,
    itemId: Long,
    uniqueId: Long,
    amount: Int,
    provenance: ItemProvenance?,
  ): ContainerSlot? {
    val item = itemRepository.findByIdOrNull(itemId) ?: return null

    return when {
      uniqueId != 0L -> container.reserveInstance(uniqueId, IN_TX_MARKER)
      !item.stackable -> container.reserveAnyInstance(itemId, IN_TX_MARKER)
      else -> container.reserveStackable(itemId, amount, IN_TX_MARKER, provenance)
    }
  }

  /** Moves everything held in one escrow into another, as an expired listing's goods become a parcel's. */
  @Transactional
  fun moveBetweenEscrows(from: ItemContainer, to: ItemContainer) {
    from.removeAllFree().forEach { add(to, it) }
  }

  /** Destroys everything free in [escrow], the rows of its copies too. @return what was destroyed */
  @Transactional
  fun destroyEscrow(escrow: ItemContainer): List<ItemContainer.DetachedItem> {
    val destroyed = escrow.removeAllFree()
    destroyed.mapNotNull { it.instance }.forEach(itemInstanceRepository::delete)

    return destroyed
  }

  /** Moves the one copy [uniqueId] out of [escrow] into a master's bag. @return what arrived, for the live inventory */
  @Transactional
  fun moveOneFromEscrow(escrow: ItemContainer, masterId: Long, uniqueId: Long): ReservedItem? {
    val instance = escrow.takeInstance(uniqueId) ?: return null
    val owner = owners.lockedMaster(masterId)
    owner.container.addInstance(instance)
    owners.save(owner)
    logFromEscrow(escrow, masterId, listOf(Goods(instance.item.id, 1, instance.id, instance.provenance)))

    return arrivedAs(slotId = 0L, ItemContainer.DetachedItem(instance.item, amount = 1, instance))
  }

  /** Moves everything held in [escrow] to a master. @return what arrived, for the live inventory */
  @Transactional
  fun moveFromEscrow(escrow: ItemContainer, masterId: Long): List<ReservedItem> {
    return moveFromEscrow(escrow, masterId, playerBestiaId = null)
  }

  /**
   * Moves the lines [slotIds] of [escrow] into the master's bag, or its bestia's when [playerBestiaId] is set.
   * @return what arrived, for the live inventory
   */
  @Transactional
  fun moveSlotsFromEscrow(
    escrow: ItemContainer, slotIds: Collection<Long>, masterId: Long, playerBestiaId: PlayerBestiaId? = null,
  ): List<ReservedItem> {
    val owner = if (playerBestiaId == null) {
      owners.lockedMaster(masterId)
    } else {
      owners.lockedPlayerBestiaOf(masterId, playerBestiaId) ?: return emptyList()
    }
    val arrived = escrow.removeFree(slotIds).map { detached ->
      add(owner.container, detached)
      arrivedAs(slotId = 0L, detached)
    }
    owners.save(owner)
    logFromEscrow(escrow, masterId, arrived.map(Goods::of))

    return arrived
  }

  /** [moveFromEscrow] into whichever body holds it: the master when [playerBestiaId] is null, else its own bestia. */
  @Transactional
  fun moveFromEscrow(escrow: ItemContainer, masterId: Long, playerBestiaId: PlayerBestiaId?): List<ReservedItem> {
    val owner = if (playerBestiaId == null) {
      owners.lockedMaster(masterId)
    } else {
      owners.lockedPlayerBestiaOf(masterId, playerBestiaId) ?: return emptyList()
    }

    val arrived = escrow.removeAllFree().map { detached ->
      add(owner.container, detached)
      arrivedAs(slotId = 0L, detached)
    }

    owners.save(owner)
    logFromEscrow(escrow, masterId, arrived.map(Goods::of))

    return arrived
  }

  private fun logFromEscrow(escrow: ItemContainer, masterId: Long, goods: List<Goods>) {
    movements.gained(masterId, goods, note = "from ${escrow.type} ${escrow.id}")
  }

  private fun move(
    tradeId: Long,
    slotIds: Set<Long>,
    from: ItemContainer,
    to: ItemContainer,
  ): List<ReservedItem> = slotIds.map { slotId ->
    val detached = from.detachReserved(slotId, tradeId)
      ?: throw TradeSettlementFailedException(tradeId, "slot $slotId vanished mid-settlement")

    add(to, detached)
    arrivedAs(slotId, detached)
  }

  private fun add(to: ItemContainer, detached: ItemContainer.DetachedItem) {
    if (detached.instance != null) {
      to.addInstance(detached.instance)
    } else {
      to.addStackable(detached.template, detached.amount, detached.provenance)
    }
  }

  private fun arrivedAs(slotId: Long, detached: ItemContainer.DetachedItem): ReservedItem {
    return ReservedItem(
      offerSlotId = slotId,
      itemId = detached.template.id,
      amount = detached.amount,
      weight = detached.instance?.weight ?: detached.template.weight,
      uniqueId = detached.instance?.id ?: 0L,
      stackable = detached.instance == null,
      durability = detached.instance?.durability ?: 0,
      maxDurability = detached.instance?.maxDurability ?: 0,
      slots = detached.instance?.slots ?: 0,
      upgradeLevel = detached.instance?.upgradeLevel ?: 0,
      itemLevel = detached.instance?.itemLevel
        ?: itemStats.itemLevelOf(detached.template.id, detached.instance?.rolledStats.orEmpty(), detached.instance?.slots ?: 0),
      rolledStats = detached.instance?.rolledStats.orEmpty(),
      provenance = detached.instance?.provenance ?: detached.provenance,
      essences = detached.instance?.essences.orEmpty(),
      heldEssence = detached.instance?.heldEssence,
      enchantments = detached.instance?.enchantments(Instant.now()).orEmpty(),
    )
  }

  /** What each side ends up receiving, so both live inventories can be rebuilt after the commit. */
  data class Settlement(
    val toMasterA: List<ReservedItem>,
    val toMasterB: List<ReservedItem>,
  )

  private fun <T> withOwnerContainer(masterId: Long, playerBestiaId: PlayerBestiaId?, block: (ItemContainer) -> T): T {
    return if (playerBestiaId == null) {
      val master = owners.lockedMaster(masterId)
      val result = block(master.container)
      owners.save(master)
      result
    } else {
      val playerBestia = owners.lockedPlayerBestia(playerBestiaId)
      val result = block(playerBestia.container)
      owners.save(playerBestia)
      result
    }
  }

  private companion object {
    private val LOG = KotlinLogging.logger { }

    /** Every writer locks in this order, so two hand-overs between the same holders cannot deadlock. */
    private val LOCK_ORDER = compareBy<ItemHolder>(
      { holder ->
        when (holder) {
          ItemHolder.Master -> 0
          is ItemHolder.Bestia -> 1
          is ItemHolder.Chest -> 2
          is ItemHolder.GuildStorage -> 3
        }
      },
      { holder ->
        when (holder) {
          ItemHolder.Master -> 0L
          is ItemHolder.Bestia -> holder.playerBestiaId
          is ItemHolder.Chest -> holder.structureId
          is ItemHolder.GuildStorage -> holder.guildId
        }
      },
    )

    /**
     * Stands in for a trade id while an escrow move or a transfer splits a stack within one transaction. Trade
     * ids count up from 1.
     */
    const val IN_TX_MARKER = Long.MIN_VALUE

    const val DESTROYED = "destroyed"
  }

  /**
   * @param fresh what was made for this grant
   * @param reattached the instance that existed before, when one came back
   */
  private class Granted(
    val goods: List<Goods>,
    val fresh: List<ItemContainer.DetachedItem> = emptyList(),
    val reattached: ItemInstance? = null,
  )

  private fun grant(
    container: ItemContainer,
    item: Item,
    amount: Int,
    uniqueId: Long,
    roll: ItemRoll? = null,
    provenance: ItemProvenance? = null,
    freshInstanceIds: List<Long> = emptyList()
  ): Granted {
    require(amount > 0) { "amount > 0 required, was $amount" }
    require(freshInstanceIds.isEmpty() || freshInstanceIds.size == amount) {
      "${freshInstanceIds.size} instance ids for $amount copies of item ${item.id}"
    }

    when {
      uniqueId != 0L -> {
        // Re-attach an instance that already exists (e.g. it was lying on the ground).
        val reattached = itemInstanceRepository.findByIdOrThrow(uniqueId)
        container.addInstance(reattached)
        return Granted(listOf(Goods(item.id, 1, uniqueId, reattached.provenance)), reattached = reattached)
      }

      item.stackable -> {
        container.addStackable(item, amount, provenance)
        return Granted(
          goods = listOf(Goods(item.id, amount, provenance = provenance)),
          fresh = listOf(ItemContainer.DetachedItem(item, amount, instance = null, provenance)),
        )
      }

      else -> {
        val copies = freshInstanceIds.ifEmpty { List(amount) { PlayerItemIds.next() } }.map { instanceId ->
          val instance = ItemInstance(
            item = item,
            provenance = provenance,
            slots = roll?.sockets ?: 0,
            itemLevel = roll?.itemLevel,
            heldEssence = roll?.heldEssence,
            id = instanceId
          )
          roll?.let { instance.assignRolledStats(it.stats) }
          itemInstanceRepository.save(instance).also { container.addInstance(it) }
        }
        return Granted(
          goods = copies.map { Goods(item.id, 1, it.id, provenance) },
          fresh = copies.map { ItemContainer.DetachedItem(item, amount = 1, instance = it) },
        )
      }
    }
  }
}
