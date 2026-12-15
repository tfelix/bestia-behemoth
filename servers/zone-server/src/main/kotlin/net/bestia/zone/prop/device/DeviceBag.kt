package net.bestia.zone.prop.device

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.ecs.core.World
import net.bestia.zone.item.container.InventoryService
import net.bestia.zone.item.ecs.CarryCheck
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.item.ecs.ItemOwner
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.item.ecs.ObtainItemIntent.CreateItemIntent
import net.bestia.zone.item.ecs.ObtainItemIntent.CreateItemsIntent
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/**
 * A bag as a device sees it: piles go in, and what the device made comes out. The bag is a master's, or that of one
 * of their bestias tending the device. The live bag changes on the tick, the database after it, the order every
 * other bag change uses.
 */
@Component
class DeviceBag(
  private val itemTemplates: ItemTemplateRegistry,
  private val inventoryService: InventoryService,
  private val asyncJobExecutor: AsyncJobExecutor,
) {

  /** How many of [itemId] [holderId] carries. */
  fun count(world: World, holderId: EntityId, itemId: Long): Int =
    world.get(holderId, Inventory::class)?.getItems()?.filter { it.itemId == itemId }?.sumOf { it.amount } ?: 0

  /** Takes [amount] of [itemId] from [holderId]'s bag, or nothing when it carries fewer. */
  fun take(world: World, holderId: EntityId, itemId: Long, amount: Int): Boolean {
    val owner = ItemOwner.of(world, holderId) ?: return false
    val inventory = world.get(holderId, Inventory::class) ?: return false
    if (amount <= 0 || count(world, holderId, itemId) < amount) return false

    inventory.takeAcrossPiles(itemId, amount)
    asyncJobExecutor.submit(key = owner.masterId) {
      if (!inventoryService.consumeAll(owner.masterId, listOf(itemId to amount), owner.playerBestiaId)) {
        // Already gone from the live bag; the database only disagrees when something raced it.
        LOG.warn { "Master ${owner.masterId} lost $amount of item $itemId into a device in the database" }
      }
    }

    return true
  }

  /** Whether [stacks] fit in [holderId]'s bag by weight, all of them together. */
  fun fits(world: World, holderId: EntityId, stacks: List<DeviceView.Stack>): Boolean {
    val weight = stacks.sumOf { (itemTemplates.weightOf(it.itemId) ?: 0) * it.amount }

    return CarryCheck.fits(world, holderId, weight)
  }

  /** How many of [wanted] items of [itemId] still fit in [holderId]'s bag by weight. */
  fun fittingAmount(world: World, holderId: EntityId, itemId: Long, wanted: Int): Int {
    val weight = itemTemplates.weightOf(itemId) ?: 0
    if (weight <= 0) return wanted

    var amount = wanted
    while (amount > 0 && !CarryCheck.fits(world, holderId, weight * amount)) amount--

    return amount
  }

  /** Grants [stacks]; the caller has checked they fit. */
  fun give(world: World, holderId: EntityId, stacks: List<DeviceView.Stack>) {
    val grants = stacks.filter { it.amount > 0 }.map { CreateItemIntent(it.itemId, it.amount) }
    if (grants.isEmpty()) return

    // Added to whatever the entity is already due this tick, because a second intent would replace the first.
    val due = world.get(holderId, CreateItemsIntent::class)?.grants.orEmpty()
    world.add(holderId, CreateItemsIntent(due + grants))
  }

  private companion object {
    val LOG = KotlinLogging.logger { }
  }
}
