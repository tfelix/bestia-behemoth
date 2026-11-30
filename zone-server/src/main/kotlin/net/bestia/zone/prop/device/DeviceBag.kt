package net.bestia.zone.prop.device

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.ecs.core.World
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.item.container.InventoryService
import net.bestia.zone.item.ecs.CarryCheck
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.item.ecs.ObtainItemIntent.CreateItemIntent
import net.bestia.zone.item.ecs.ObtainItemIntent.CreateItemsIntent
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/**
 * The master's bag as a device sees it: piles go in, and what the device made comes out. The live bag changes on
 * the tick, the database after it, the order every other bag change uses.
 */
@Component
class DeviceBag(
  private val itemTemplates: ItemTemplateRegistry,
  private val inventoryService: InventoryService,
  private val asyncJobExecutor: AsyncJobExecutor,
) {

  /** How many of [itemId] the master carries. */
  fun count(world: World, masterEntityId: EntityId, itemId: Long): Int =
    world.get(masterEntityId, Inventory::class)?.getItems()?.filter { it.itemId == itemId }?.sumOf { it.amount } ?: 0

  /** Takes [amount] of [itemId] from the master's bag, or nothing when they carry fewer. */
  fun take(world: World, masterEntityId: EntityId, itemId: Long, amount: Int): Boolean {
    val masterId = world.get(masterEntityId, Master::class)?.masterId ?: return false
    val inventory = world.get(masterEntityId, Inventory::class) ?: return false
    if (amount <= 0 || count(world, masterEntityId, itemId) < amount) return false

    inventory.takeAcrossPiles(itemId, amount)
    asyncJobExecutor.submit(key = masterId) {
      if (!inventoryService.consumeAll(masterId, listOf(itemId to amount))) {
        // Already gone from the live bag; the database only disagrees when something raced it.
        LOG.warn { "Master $masterId lost $amount of item $itemId into a device in the database" }
      }
    }

    return true
  }

  /** Whether [stacks] fit in the master's bag by weight, all of them together. */
  fun fits(world: World, masterEntityId: EntityId, stacks: List<DeviceView.Stack>): Boolean {
    val weight = stacks.sumOf { (itemTemplates.weightOf(it.itemId) ?: 0) * it.amount }

    return CarryCheck.fits(world, masterEntityId, weight)
  }

  /** Grants [stacks]; the caller has checked [fits]. */
  fun give(world: World, masterEntityId: EntityId, stacks: List<DeviceView.Stack>) {
    val grants = stacks.filter { it.amount > 0 }.map { CreateItemIntent(it.itemId, it.amount) }
    if (grants.isEmpty()) return

    // Added to whatever the entity is already due this tick, because a second intent would replace the first.
    val due = world.get(masterEntityId, CreateItemsIntent::class)?.grants.orEmpty()
    world.add(masterEntityId, CreateItemsIntent(due + grants))
  }

  private companion object {
    val LOG = KotlinLogging.logger { }
  }
}
