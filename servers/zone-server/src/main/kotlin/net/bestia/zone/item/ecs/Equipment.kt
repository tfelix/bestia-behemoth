package net.bestia.zone.item.ecs

import net.bestia.zone.item.enchant.ActiveItemEnchantment
import net.bestia.zone.item.enchant.HeldItemEnchantment
import net.bestia.zone.item.ItemProvenance
import net.bestia.zone.item.essence.Essence
import net.bestia.zone.item.stat.StatValue
import net.bestia.zone.ecs.core.DirtyFlag
import net.bestia.zone.sync.Dirtyable
import net.bestia.zone.sync.SyncTargets
import net.bestia.zone.ecs.core.Component
import net.bestia.zone.ecs.core.World
import net.bestia.zone.battle.gear.ArmorType
import net.bestia.zone.item.equip.EquipmentSlot
import net.bestia.zone.item.equip.hasEquipSlot
import net.bestia.zone.message.EntitySMSG
import net.bestia.zone.util.EntityId
import java.time.Instant

/**
 * The live view of what an entity is wearing, mirroring the [net.bestia.zone.item.equip.EquipmentSlot]
 * markers on its durable [net.bestia.zone.item.persistence.ItemContainer] slots the same way
 * [Inventory] mirrors the container's stacks.
 *
 * [availableSlotMask] and [wearableArmorTypeMask] are what the entity's *body* allows (everything for a
 * master, the species masks for a bestia). They stay server-side: the client derives the same information
 * from its own static bestia DB, so they are never part of [toEntityMessage].
 */
data class Equipment(
  val availableSlotMask: Int,
  val wearableArmorTypeMask: Int = ArmorType.ALL,
  /** Replaced on every change and never written to, so [getWorn] can hand it out without a copy. */
  private var worn: Map<EquipmentSlot, EquippedItem> = emptyMap(),
  /** Ammo item ids in the order they are shot. The ammo itself stays in the bag. */
  private val quiver: MutableList<Long> = mutableListOf()
) : Component, Dirtyable {
  override val dirtyFlag = DirtyFlag()

  /**
   * One worn item. [uniqueId] is the id of the backing
   * [net.bestia.zone.item.persistence.ItemInstance]. Stackable gear is worn as a copy split off its pile,
   * so every worn item has one.
   */
  data class EquippedItem(
    val itemId: Long,
    val uniqueId: Long,
    /** Mirrors [net.bestia.zone.item.persistence.ItemInstance.upgradeLevel] so equip scripts can scale off it. */
    val upgradeLevel: Int = 0,

    /** Wear on the backing instance, both zero for gear that does not wear. */
    val durability: Int = 0,
    val maxDurability: Int = 0,

    /** Sockets of the backing instance. */
    val slots: Int = 0,

    val itemLevel: Int = 0,
    val rolledStats: List<StatValue> = emptyList(),
    val provenance: ItemProvenance? = null,
    val essences: List<Essence> = emptyList(),
    val enchantments: List<ActiveItemEnchantment> = emptyList()
  ) {
    val isBroken: Boolean
      get() = maxDurability > 0 && durability <= 0
  }

  fun isSlotAvailable(slot: EquipmentSlot): Boolean = availableSlotMask.hasEquipSlot(slot)

  /** Gear without an armor type is not armor, so every body can wear it. */
  fun canWearArmorType(type: ArmorType?): Boolean {
    return type == null || (wearableArmorTypeMask and type.bit) != 0
  }

  fun get(slot: EquipmentSlot): EquippedItem? = worn[slot]

  /** A snapshot. The same instance as before means that no worn item changed since. */
  fun getWorn(): Map<EquipmentSlot, EquippedItem> {
    return worn
  }

  fun getQuiver(): List<Long> {
    return quiver.toList()
  }

  fun isWorn(uniqueId: Long): Boolean = slotOf(uniqueId) != null

  fun slotOf(uniqueId: Long): EquipmentSlot? {
    if (uniqueId == 0L) return null

    return worn.entries.firstOrNull { it.value.uniqueId == uniqueId }?.key
  }

  /**
   * Puts [item] into [slot]. Returns false without changing anything if the entity has no such slot
   * or it is already occupied - the caller is expected to have asked
   * [net.bestia.zone.item.equip.EquipmentService] first, this is only the last structural guard.
   */
  fun equip(slot: EquipmentSlot, item: EquippedItem): Boolean {
    if (!isSlotAvailable(slot) || worn.containsKey(slot)) {
      return false
    }

    worn = worn + (slot to item)
    markDirty()

    return true
  }

  /** Swaps what [slot] holds for a newer snapshot of the same copy, such as a torch that burnt a little further. */
  fun replace(slot: EquipmentSlot, item: EquippedItem) {
    require(worn[slot]?.uniqueId == item.uniqueId) { "$slot does not hold copy ${item.uniqueId}" }
    worn = worn + (slot to item)
    markDirty()
  }

  fun unequip(slot: EquipmentSlot): EquippedItem? {
    val removed = worn[slot] ?: return null
    worn = worn - slot
    markDirty()

    return removed
  }

  /**
   * Points the quiver at [itemIds]. Returns false without changing anything for more than [QUIVER_SIZE] entries
   * or a repeated one. Whether each id is ammo is the caller's question, it needs the catalogue.
   */
  fun setQuiver(itemIds: List<Long>): Boolean {
    if (itemIds.size > QUIVER_SIZE || itemIds.toSet().size != itemIds.size) {
      return false
    }

    quiver.clear()
    quiver.addAll(itemIds)
    markDirty()

    return true
  }

  override fun toEntityMessage(entityId: Long, removed: Boolean): EntitySMSG {
    val now = Instant.now()

    return EquipmentComponentSMSG(
      entityId = entityId,
      items = worn.map { (slot, item) ->
        EquipmentComponentSMSG.EquippedItem(
          slot = slot.ordinal,
          itemId = item.itemId.toInt(),
          uniqueId = item.uniqueId,
          durability = item.durability,
          maxDurability = item.maxDurability,
          slots = item.slots,
          upgradeLevel = item.upgradeLevel,
          itemLevel = item.itemLevel,
          rolledStats = item.rolledStats,
          provenance = item.provenance,
          essences = item.essences,
          enchantments = HeldItemEnchantment.of(item.enchantments, now)
        )
      },
      quiverItemIds = quiver.toList()
    )
  }

  override fun syncTargets(world: World, entityId: EntityId): SyncTargets = SyncTargets.OwnerOnly

  companion object {
    const val QUIVER_SIZE = 5
  }
}
