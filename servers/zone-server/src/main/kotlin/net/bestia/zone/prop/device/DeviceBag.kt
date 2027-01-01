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
import net.bestia.zone.persistence.retryingTransientFailures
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

  /**
   * Takes [amount] of [itemId] from [holderId]'s bag, or nothing when it carries fewer. Once the database answered,
   * one of the two runs on the tick: [whenPaid], or [whenRefused], and then the device must not keep the goods.
   */
  fun take(
    world: World,
    holderId: EntityId,
    itemId: Long,
    amount: Int,
    whenPaid: World.() -> Unit = {},
    whenRefused: World.() -> Unit = {},
  ): Boolean {
    val owner = ItemOwner.of(world, holderId) ?: return false
    val inventory = world.get(holderId, Inventory::class) ?: return false
    if (amount <= 0) return false

    val taken = inventory.takeAcrossPiles(itemId, amount) ?: return false
    asyncJobExecutor.submit(key = owner.masterId) {
      val payment = payDurably(owner, itemId, amount)
      world.post {
        if (payment == Payment.ROLLED_BACK) get(holderId, Inventory::class)?.addItems(taken)
        if (payment == Payment.PAID) whenPaid() else whenRefused()
      }
    }

    return true
  }

  private enum class Payment {
    PAID,

    /** The live bag showed more than the database holds, so the goods stay gone, as in `ItemHandover`. */
    NOT_HELD,
    ROLLED_BACK,
  }

  private fun payDurably(owner: ItemOwner, itemId: Long, amount: Int): Payment {
    return try {
      val isPaid = retryingTransientFailures {
        inventoryService.consumeAll(owner.masterId, listOf(itemId to amount), owner.playerBestiaId)
      }
      if (!isPaid) LOG.warn { "Master ${owner.masterId} did not hold the $amount of item $itemId put into a device" }

      if (isPaid) Payment.PAID else Payment.NOT_HELD
    } catch (e: Exception) {
      LOG.error(e) { "Putting $amount of item $itemId of master ${owner.masterId} into a device rolled back" }
      Payment.ROLLED_BACK
    }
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
