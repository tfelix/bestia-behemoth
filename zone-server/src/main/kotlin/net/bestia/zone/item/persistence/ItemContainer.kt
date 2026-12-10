package net.bestia.zone.item.persistence

import jakarta.persistence.CascadeType
import jakarta.persistence.CollectionTable
import jakarta.persistence.Column
import jakarta.persistence.ElementCollection
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.type.SqlTypes
import jakarta.persistence.FetchType
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.JoinColumn
import jakarta.persistence.OneToMany
import jakarta.persistence.OrderColumn
import jakarta.persistence.Table
import net.bestia.zone.item.ItemProvenance
import net.bestia.zone.item.equip.EquipmentSlot

/**
 * A first-class item container - the single place items are held. Masters, player bestias, NPCs,
 * storage and mail all own one, replacing the old master-anchored `inventory_item` model that
 * could not represent an item outside a master's inventory. Ground items are the one deliberate
 * exception: they live as spatial ECS entities rather than in a container (they still reference the
 * held [ItemInstance] by id so nothing is lost while an item is in transit).
 *
 * All stacking/merging logic lives here so it exists in exactly one place; persistence orchestration
 * (transactions, minting/loading [ItemInstance] rows) is done by
 * [net.bestia.zone.item.container.InventoryService].
 *
 * Worn equipment is *also* held here, marked by [ContainerSlot.equippedIn] rather than moved
 * elsewhere - see [equip]. Consequently, every removal path refuses to hand out a slot that is
 * currently worn: you cannot drop, trade away or consume what you are wearing without taking it
 * off first.
 *
 * Items promised to an open trade are marked the same way, by [ContainerSlot.reservedByTradeId] -
 * see [reserveInstance]. Every path that hands an item out or counts what is held therefore asks
 * [ContainerSlot.isFree] rather than looking only at wear, so an offered item cannot also be
 * dropped, eaten or fed to a craft while it sits in the trade window.
 */
@Entity
@Table(name = "item_container")
class ItemContainer(
  @Enumerated(EnumType.STRING)
  // Not a native enum column, so `ddl-auto: update` can take a new type.
  @JdbcTypeCode(SqlTypes.VARCHAR)
  @Column(nullable = false)
  val type: Type,
) {

  @OneToMany(mappedBy = "container", cascade = [CascadeType.ALL], orphanRemoval = true)
  private val _slots: MutableSet<ContainerSlot> = mutableSetOf()

  val slots: List<ContainerSlot> get() = _slots.toList()

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  val id: Long = 0

  /** The live quiver's durable twin, see [net.bestia.zone.item.ecs.Equipment.getQuiver]. */
  @ElementCollection(fetch = FetchType.EAGER)
  @CollectionTable(name = "item_container_quiver", joinColumns = [JoinColumn(name = "container_id")])
  @OrderColumn(name = "position")
  @Column(name = "item_id", nullable = false)
  private val _quiver: MutableList<Long> = mutableListOf()

  val quiver: List<Long> get() = _quiver.toList()

  fun setQuiver(itemIds: List<Long>) {
    _quiver.clear()
    _quiver.addAll(itemIds)
  }

  /**
   * Adds a plain, stackable item: merges into the existing pile of the same template and [provenance] if one
   * exists, otherwise starts a new pile. Never merges into an instance slot.
   */
  fun addStackable(item: Item, amount: Int, provenance: ItemProvenance? = null) {
    require(amount > 0) { "amount > 0 required, was $amount" }
    val existing = freePile(item.id, provenance)
    if (existing != null) {
      existing.amount += amount
    } else {
      _slots.add(ContainerSlot(container = this, item = item, amount = amount, provenance = provenance))
    }
  }

  /** How much the free pile of [itemId] made by [provenance] holds; 0 when there is none. */
  fun pileAmount(itemId: Long, provenance: ItemProvenance?): Int = freePile(itemId, provenance)?.amount ?: 0

  /**
   * The one free pile of [itemId] made by [provenance]. Free, not merely unequipped: merging into a reserved
   * pile would quietly enlarge an offer the player has already locked.
   */
  private fun freePile(itemId: Long, provenance: ItemProvenance?): ContainerSlot? =
    _slots.firstOrNull { it.isStackable && it.isFree && it.item?.id == itemId && it.provenance == provenance }

  /** Places a unique instance into its own non-merging slot. */
  fun addInstance(instance: ItemInstance) {
    _slots.add(ContainerSlot(container = this, itemInstance = instance))
  }

  /**
   * Wears an item in [slot]. Rejects (returns false) when the slot is already occupied, the item is
   * not held here, is not an [Item.ItemType.EQUIP], or belongs in a different slot. Callers that
   * also need to decide *whether the wearer is allowed* to wear it go through
   * [net.bestia.zone.item.equip.EquipmentService] first - this only enforces the item/container
   * rules.
   *
   * [uniqueId] names the exact instance to wear. It may legitimately be 0 for an item obtained this
   * session whose instance row was minted after the live ECS copy was made (see
   * [net.bestia.zone.item.ecs.Inventory.Item]); the item is then located by [itemId] instead,
   * picking any held, not-yet-worn copy - which is equivalent, since copies of one non-stackable
   * template are interchangeable at this point. Stackable gear is worn through [equipFromPile].
   */
  fun equip(itemId: Long, uniqueId: Long, slot: EquipmentSlot): Boolean {
    if (_slots.any { it.equippedIn == slot }) return false

    val candidate = if (uniqueId != 0L) {
      _slots.firstOrNull { it.uniqueId == uniqueId && it.isFree }
    } else {
      _slots.firstOrNull { !it.isStackable && it.isFree && it.template.id == itemId }
    } ?: return false

    val template = candidate.template
    if (!template.isWornIn(slot)) return false

    candidate.equippedIn = slot
    return true
  }

  /**
   * Wears one copy off the free pile of [item] made by [provenance] in [slot]. The pile shrinks by one and the
   * worn copy becomes the instance [mint] makes, because only an instance can carry wear: a lit torch burns
   * down, the torches still in the pile do not.
   */
  fun equipFromPile(item: Item, provenance: ItemProvenance?, slot: EquipmentSlot, mint: () -> ItemInstance): Boolean {
    if (_slots.any { it.equippedIn == slot }) return false
    if (!item.isWornIn(slot)) return false
    val pile = freePile(item.id, provenance) ?: return false

    pile.amount -= 1
    if (pile.amount <= 0) {
      _slots.remove(pile)
    }
    val worn = ContainerSlot(container = this, itemInstance = mint())
    worn.equippedIn = slot
    _slots.add(worn)

    return true
  }

  /** Takes whatever is worn in [slot] off, returning its slot, or null if nothing was worn there. */
  fun unequip(slot: EquipmentSlot): ContainerSlot? {
    val worn = _slots.firstOrNull { it.equippedIn == slot } ?: return null
    worn.equippedIn = null
    return worn
  }

  /** Everything currently worn, keyed by the slot it is worn in. */
  fun equipped(): Map<EquipmentSlot, ContainerSlot> =
    _slots.mapNotNull { slot -> slot.equippedIn?.let { it to slot } }.toMap()

  /**
   * Removes [amount] of a plain stackable item identified by its template id, across every free pile of it in
   * [ItemProvenance.TAKE_ORDER], or nothing at all. Returns false if not enough is present. Does not touch
   * instance slots.
   */
  fun removeStackable(itemId: Long, amount: Int): Boolean {
    require(amount > 0) { "amount > 0 required, was $amount" }
    val piles = _slots.filter { it.isStackable && it.isFree && it.item?.id == itemId }
      .sortedWith(compareBy(ItemProvenance.TAKE_ORDER) { it.provenance })
    if (piles.sumOf { it.amount } < amount) return false

    var remaining = amount
    for (pile in piles) {
      val taken = minOf(pile.amount, remaining)
      pile.amount -= taken
      remaining -= taken
      if (pile.amount <= 0) {
        _slots.remove(pile)
      }
      if (remaining == 0) break
    }
    return true
  }

  /**
   * Detaches the instance slot with the given [uniqueId] and returns its [ItemInstance] (the
   * instance row is intentionally kept alive - it just leaves this container). Returns null if no
   * such instance is held here.
   */
  fun takeInstance(uniqueId: Long): ItemInstance? {
    val slot = _slots.firstOrNull { it.uniqueId == uniqueId && uniqueId != 0L } ?: return null
    if (!slot.isFree) return null
    _slots.remove(slot)
    return slot.itemInstance
  }

  /**
   * Removes and returns one held item matching [itemId], preferring an instance slot so a unique
   * item's identity is preserved on e.g. a drop. Returns the detached [ItemInstance] (null for a
   * plain stackable) so the caller can carry its identity onward. [amount] is only used for the
   * stackable case; an instance always removes exactly one.
   *
   * A non-zero [uniqueId] names the exact copy to take, and nothing else will do: two copies of one
   * template can be meaningfully different (two charts are two different maps), so a named copy that
   * turns out to be worn, promised to a trade, or gone returns null rather than quietly taking the
   * other one. Zero means "any free copy" - the caller either holds a stack, or holds an instance
   * whose row was minted after its inventory copy was made and cannot name it yet (see [equip]).
   */
  fun removeOne(itemId: Long, amount: Int, uniqueId: Long = 0L): RemovedItem? {
    if (uniqueId != 0L) {
      val named = _slots.firstOrNull { it.uniqueId == uniqueId && it.isFree && it.template.id == itemId }
        ?: return null
      _slots.remove(named)
      return RemovedItem(uniqueId = named.uniqueId, instance = named.itemInstance)
    }

    val instanceSlot = _slots.firstOrNull { !it.isStackable && it.isFree && it.template.id == itemId }
    if (instanceSlot != null) {
      _slots.remove(instanceSlot)
      return RemovedItem(uniqueId = instanceSlot.uniqueId, instance = instanceSlot.itemInstance)
    }
    return if (removeStackable(itemId, amount)) RemovedItem(uniqueId = 0L, instance = null) else null
  }

  /**
   * Removes what the player named: the instance [uniqueId], or [amount] from the pile of [itemId] made by
   * [provenance] when [uniqueId] is 0. Unlike [removeOne], never falls back to another copy or pile, since two
   * piles of one item can come from different makers.
   */
  fun removeNamed(itemId: Long, amount: Int, uniqueId: Long, provenance: ItemProvenance?): RemovedItem? {
    if (uniqueId != 0L) {
      return removeOne(itemId, amount, uniqueId)
    }

    val pile = freePile(itemId, provenance)?.takeIf { it.amount >= amount } ?: return null
    pile.amount -= amount
    if (pile.amount <= 0) {
      _slots.remove(pile)
    }

    return RemovedItem(uniqueId = 0L, instance = null)
  }

  /** Detaches every free slot and answers what left; worn and promised items stay. Instance rows stay alive. */
  fun removeAllFree(): List<DetachedItem> {
    val free = _slots.filter { it.isFree }
    _slots.removeAll(free.toSet())

    return free.map { it.detached() }
  }

  /** Detaches the free slots among [slotIds] and answers what left. Instance rows stay alive. */
  fun removeFree(slotIds: Collection<Long>): List<DetachedItem> {
    val taken = _slots.filter { it.isFree && it.id in slotIds }
    _slots.removeAll(taken.toSet())

    return taken.map { it.detached() }
  }

  /** How much of [itemId] is actually available to spend - worn and promised copies do not count. */
  fun hasItem(itemId: Long, minAmount: Int = 1): Boolean {
    return freeAmount(itemId) >= minAmount
  }

  fun freeAmount(itemId: Long): Int {
    return _slots.filter { it.isFree && it.template.id == itemId }.sumOf { it.amount }
  }

  /**
   * Promises the instance held under [uniqueId] to [tradeId], leaving it here but out of reach of every
   * other path. Returns the marked slot, or null when it is not held, is worn, or is already promised.
   */
  fun reserveInstance(uniqueId: Long, tradeId: Long): ContainerSlot? {
    if (uniqueId == 0L) return null
    val slot = _slots.firstOrNull { it.uniqueId == uniqueId && it.isFree } ?: return null

    slot.reservedByTradeId = tradeId

    return slot
  }

  /**
   * Promises one non-stackable copy of [itemId] to [tradeId], for an instance item whose row was minted
   * after the live inventory copy was made and whose id the caller therefore cannot know yet. Copies of one
   * non-stackable template are interchangeable at this point, so any free one will do - the same fallback
   * [equip] makes, for the same reason.
   */
  fun reserveAnyInstance(itemId: Long, tradeId: Long): ContainerSlot? {
    val slot = _slots.firstOrNull { !it.isStackable && it.isFree && it.template.id == itemId } ?: return null

    slot.reservedByTradeId = tradeId

    return slot
  }

  /**
   * Promises [amount] of a plain stackable item to [tradeId] by **splitting** it off into a slot of its own:
   * the free pile shrinks and a new, marked slot holds exactly what was offered.
   *
   * Splitting rather than marking the whole pile is what lets a player offer 100 of their 500 arrows and go
   * on shooting the rest. It is also why [addStackable] and [removeStackable] have to skip reserved slots -
   * otherwise the next grant or spend would reach straight back into the offer.
   *
   * @return the new reserved slot, or null when that much is not freely held
   */
  fun reserveStackable(itemId: Long, amount: Int, tradeId: Long, provenance: ItemProvenance? = null): ContainerSlot? {
    require(amount > 0) { "amount > 0 required, was $amount" }
    val source = freePile(itemId, provenance) ?: return null
    if (source.amount < amount) return null

    source.amount -= amount
    if (source.amount <= 0) {
      _slots.remove(source)
    }

    val reserved = ContainerSlot(container = this, item = source.template, amount = amount, provenance = provenance)
    reserved.reservedByTradeId = tradeId
    _slots.add(reserved)

    return reserved
  }

  /** Everything currently promised to [tradeId]. */
  fun reservedSlots(tradeId: Long): List<ContainerSlot> =
    _slots.filter { it.reservedByTradeId == tradeId }

  /**
   * Gives one promised slot back to its owner, merging a plain stack into whatever free pile of the same
   * template is already there so a retracted offer does not leave the inventory fragmented.
   *
   * @return false when [slotId] is not a slot promised to [tradeId]
   */
  fun releaseReservation(slotId: Long, tradeId: Long): Boolean {
    val slot = _slots.firstOrNull { it.id == slotId && it.reservedByTradeId == tradeId } ?: return false

    release(slot)

    return true
  }

  /** Gives every slot promised to [tradeId] back, for a trade that ended without an exchange. */
  fun releaseAllReservations(tradeId: Long) {
    reservedSlots(tradeId).forEach { release(it) }
  }

  private fun release(slot: ContainerSlot) {
    // Fold the split pile back into whatever free one is already there, so retracting an offer does not
    // leave the inventory carrying two half stacks of the same thing. Looked up while the slot is still
    // promised, so the search cannot find the slot itself.
    val target = if (slot.isStackable) freePile(slot.template.id, slot.provenance) else null

    slot.reservedByTradeId = null

    if (target != null) {
      target.amount += slot.amount
      _slots.remove(slot)
    }
  }

  /**
   * Detaches a slot promised to [tradeId] so settlement can hand it to the other party. The [ItemInstance]
   * is intentionally kept alive - it is changing owner, not ceasing to exist.
   *
   * @return what was detached, or null when the slot is no longer promised to this trade
   */
  fun detachReserved(slotId: Long, tradeId: Long): DetachedItem? {
    val slot = _slots.firstOrNull { it.id == slotId && it.reservedByTradeId == tradeId } ?: return null

    _slots.remove(slot)

    return slot.detached()
  }

  private fun ContainerSlot.detached() =
    DetachedItem(template = template, amount = amount, instance = itemInstance, provenance = provenance)

  data class RemovedItem(val uniqueId: Long, val instance: ItemInstance?)

  /**
   * A slot lifted out of one container to be put into another. Carries the template as well as the optional
   * instance, because a plain stack has no instance to carry it.
   */
  data class DetachedItem(
    val template: Item,
    val amount: Int,
    val instance: ItemInstance?,
    /** A pile's maker. An instance carries its own. */
    val provenance: ItemProvenance? = null,
  )

  enum class Type { MASTER, BESTIA, NPC, STORAGE, MAIL, BUNDLE, ALBUM }
}
