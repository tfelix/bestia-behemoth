package net.bestia.zone.item.ecs

import net.bestia.zone.battle.GearWear
import net.bestia.zone.battle.attack.ThreadLocalRandomSource
import net.bestia.zone.battle.ecs.status.CombatStats
import net.bestia.zone.battle.gear.ToolTerm
import net.bestia.zone.battle.ecs.effects.StatusEffects
import net.bestia.zone.battle.ecs.status.IsStatusValueDirty
import net.bestia.zone.battle.status.scripts.GearCoating
import net.bestia.zone.ecs.core.World
import net.bestia.zone.item.container.InventoryService
import net.bestia.zone.item.enchant.AltarTier
import net.bestia.zone.item.enchant.ItemEnchantmentId
import net.bestia.zone.item.equip.EquipmentSlot
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.persistence.MergedWrites
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component
import java.util.Random

/**
 * Wears the weapon in hand down for a fight, the way `LightSourceSystem` burns a torch, less under a [GearCoating]. A
 * weapon worn to zero durability falls out of the hand, and `EquipmentService` refuses it until it is repaired.
 */
@Component
class EquipmentWear(
  private val equipmentChanges: EquipmentChanges,
  private val inventoryService: InventoryService,
  private val asyncJobExecutor: AsyncJobExecutor,
  private val random: Random = ThreadLocalRandomSource,
) : GearWear {

  private val wear = MergedWrites<Long, Int>(asyncJobExecutor) { _, later -> later }

  override fun wearWeapon(world: World, entityId: EntityId, durability: Int) {
    val equipment = world.get(entityId, Equipment::class) ?: return
    val weapon = equipment.get(EquipmentSlot.RIGHT_HAND) ?: return
    if (weapon.maxDurability <= 0 || weapon.isBroken) return
    val coated = GearCoating.wearKeptPercent(world.get(entityId, StatusEffects::class))
    val kept = coated * everlastingKeptPercent(weapon) / 100
    val loss = durability * kept / 100
    if (loss <= 0 || spared(world, entityId)) return

    val worn = weapon.copy(durability = (weapon.durability - loss).coerceAtLeast(0))
    equipment.replace(EquipmentSlot.RIGHT_HAND, worn)
    if (worn.isBroken) {
      equipmentChanges.takeOff(equipment, world.get(entityId, Inventory::class), EquipmentSlot.RIGHT_HAND)
      world.add(entityId, IsStatusValueDirty)
    }

    val owner = ItemOwner.of(world, entityId) ?: return
    wear.enqueue(owner.masterId, worn.uniqueId, worn.durability) { inventoryService.recordWear(worn.uniqueId, it) }
    if (worn.isBroken) {
      asyncJobExecutor.submit(key = owner.masterId) {
        inventoryService.unequip(owner.masterId, owner.playerBestiaId, EquipmentSlot.RIGHT_HAND)
      }
    }
  }

  /** An Everlasting weapon wears 4% less a point, and not at all once bound with a Crystal of Eternity. */
  private fun everlastingKeptPercent(weapon: Equipment.EquippedItem): Int {
    val points = weapon.enchantments.find { it.enchantment == ItemEnchantmentId.EVERLASTING }?.strength ?: return 100
    if (points >= AltarTier.ETERNITY.points) return 0

    return (100 - EVERLASTING_PERCENT_PER_POINT * points).coerceAtLeast(0)
  }

  /** A Tough Grip essence in the hand's tool: a chance a use wears nothing, since a use costs only a point or two. */
  private fun spared(world: World, entityId: EntityId): Boolean {
    val cut = world.get(entityId, CombatStats::class)?.values?.toolPercent(ToolTerm.WEAR_CUT) ?: 0

    return random.nextInt(100) < cut
  }

  private companion object {
    const val EVERLASTING_PERCENT_PER_POINT = 4
  }
}
