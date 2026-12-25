package net.bestia.zone.item.ammo

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.battle.Element
import net.bestia.zone.battle.RangedWeapon
import net.bestia.zone.battle.ammo.AmmoEffectRegistry
import net.bestia.zone.battle.ammo.AmmoSupply
import net.bestia.zone.battle.ammo.Ammunition
import net.bestia.zone.battle.ammo.AmmoType
import net.bestia.zone.battle.ecs.status.IsStatusValueDirty
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.ecs.core.World
import net.bestia.zone.item.container.InventoryService
import net.bestia.zone.item.ecs.Equipment
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.item.ecs.ItemOwner
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.item.equip.EquipmentSlot
import net.bestia.zone.item.stat.ItemStatCatalog
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.persistence.MergedWrites
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/**
 * The quiver and the bag behind [AmmoSupply]. Runs on the tick: the live bag goes first and the database follows
 * behind, keyed by the master like every other item write.
 */
@Component
class QuiverAmmoSupply(
  private val templates: ItemTemplateRegistry,
  private val itemStats: ItemStatCatalog,
  private val effects: AmmoEffectRegistry,
  private val inventoryService: InventoryService,
  private val asyncJobExecutor: AsyncJobExecutor,
) : AmmoSupply {

  private val spending = MergedWrites<BagItem, Int>(asyncJobExecutor) { waiting, later -> waiting + later }
  private val wear = MergedWrites<Long, Int>(asyncJobExecutor) { _, later -> later }

  override val reads: ComponentClassSet = READS

  override val writes: ComponentClassSet = WRITES

  override fun nextFor(world: World, entityId: EntityId, weapon: RangedWeapon): Ammunition? {
    val quiver = world.get(entityId, Equipment::class)?.getQuiver() ?: return null
    val inventory = world.get(entityId, Inventory::class) ?: return null

    val itemId = quiver.firstOrNull { fits(it, weapon) && heldAmount(inventory, it) > 0 } ?: return null

    return ammunitionOf(itemId)
  }

  override fun draw(world: World, entityId: EntityId, ammunition: Ammunition): Boolean {
    return spendOne(world, entityId, ammunition.itemId)
  }

  override fun hasThrownSpare(world: World, entityId: EntityId): Boolean {
    return nextThrown(world, entityId) != null
  }

  override fun drawThrown(world: World, entityId: EntityId): Ammunition? {
    val ammunition = nextThrown(world, entityId) ?: return null

    return ammunition.takeIf { draw(world, entityId, it) }
  }

  /** Thrown ammo only leaves an empty right hand, see `EquipmentStatusContributor`. */
  private fun nextThrown(world: World, entityId: EntityId): Ammunition? {
    if (world.get(entityId, Equipment::class)?.get(EquipmentSlot.RIGHT_HAND) != null) return null

    return nextFor(world, entityId, ANY_THROW)
  }

  private fun spendOne(world: World, entityId: EntityId, itemId: Long): Boolean {
    val inventory = world.get(entityId, Inventory::class) ?: return false
    val template = templates.templateOf(itemId)
    if (template?.isReturning == true) {
      return wearOne(world, entityId, inventory, itemId)
    }

    if (!inventory.removeFromStack(itemId, 1)) {
      return false
    }
    if (template?.thrownWeapon != null && shotsLeft(inventory, template) == 0) {
      // The throw's reach came from this pile; the next thrown entry may reach differently.
      world.add(entityId, IsStatusValueDirty)
    }

    val owner = ItemOwner.of(world, entityId) ?: return true
    spending.enqueue(owner.masterId, BagItem(owner, itemId), 1) { amount ->
      val spent = inventoryService.consumeAll(owner.masterId, listOf(itemId to amount), owner.playerBestiaId)
      if (!spent) {
        LOG.warn { "Master ${owner.masterId} shot ${amount}x ammo $itemId the database no longer holds" }
      }
    }

    return true
  }

  /** A returning piece comes back to hand: the throw costs it a point of wear, and the last point breaks it. */
  private fun wearOne(world: World, entityId: EntityId, inventory: Inventory, itemId: Long): Boolean {
    val piece = inventory.getItems().firstOrNull { it.itemId == itemId && it.durability > 0 } ?: return false
    val durability = piece.durability - 1
    val broken = durability == 0
    if (broken) {
      inventory.removeByUniqueId(piece.uniqueId)
      world.add(entityId, IsStatusValueDirty)
    } else {
      inventory.mirrorWear(piece.uniqueId, durability, piece.maxDurability)
    }

    val owner = ItemOwner.of(world, entityId) ?: return true
    if (broken) {
      asyncJobExecutor.submit(key = owner.masterId) {
        inventoryService.destroyInstance(owner.masterId, piece.uniqueId, owner.playerBestiaId)
      }
    } else {
      wear.enqueue(owner.masterId, piece.uniqueId, durability) { inventoryService.recordWear(piece.uniqueId, it) }
    }

    return true
  }

  private fun fits(itemId: Long, weapon: RangedWeapon): Boolean {
    val template = templates.templateOf(itemId) ?: return false

    return template.isAmmo && template.ammoType == weapon.ammoType
  }

  private fun heldAmount(inventory: Inventory, itemId: Long): Int {
    return templates.templateOf(itemId)?.let { shotsLeft(inventory, it) } ?: 0
  }

  private fun ammunitionOf(itemId: Long): Ammunition {
    val template = templates.templateOf(itemId)

    return Ammunition(
      itemId = itemId,
      attack = itemStats.sheetOf(itemId).attack,
      element = template?.element ?: Element.NORMAL,
      effect = effects.effectOf(template?.script)
    )
  }

  private data class BagItem(val owner: ItemOwner, val itemId: Long)

  companion object {
    private val LOG = KotlinLogging.logger { }

    /** Matches every thrown quiver entry: [fits] only compares the ammo type. */
    private val ANY_THROW = RangedWeapon(range = 0, ammoType = AmmoType.THROWN)

    /** The quiver, and whose bag an arrow comes out of. */
    val READS: ComponentClassSet = setOf(Equipment::class, Master::class, OwnedBestia::class)

    val WRITES: ComponentClassSet = setOf(Inventory::class, IsStatusValueDirty::class)

    /** How many more shots the bag holds of [template]: the pile's size, or the returning pieces left unbroken. */
    fun shotsLeft(inventory: Inventory, template: ItemTemplateRegistry.Template): Int {
      val copies = inventory.getItems().filter { it.itemId == template.id }

      return if (template.isReturning) copies.count { it.durability > 0 } else copies.filter { it.isStackable }.sumOf { it.amount }
    }
  }
}
