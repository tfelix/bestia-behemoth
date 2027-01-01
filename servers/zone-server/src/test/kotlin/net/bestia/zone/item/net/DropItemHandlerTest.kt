package net.bestia.zone.item.net

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.entity.ecs.Dead
import net.bestia.zone.entity.ecs.DeadActionGuard
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.ecs.core.SequentialEntityIdGenerator
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.item.ecs.DropSave
import net.bestia.zone.item.ecs.Equipment
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.item.container.InventoryService
import net.bestia.zone.item.persistence.ItemContainer
import net.bestia.zone.item.persistence.LootItemEntityPersister
import net.bestia.zone.item.persistence.LootSnapshot
import net.bestia.zone.item.equip.EquipmentSlot
import net.bestia.zone.item.equip.EquipmentSlots
import net.bestia.zone.item.loot.LootItemEntitySpawner
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.message.OperationErrorSMSG
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.protocol.OperationErrorProto.OpError
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import net.bestia.zone.item.enchant.ActiveItemEnchantment
import net.bestia.zone.item.enchant.ItemEnchantmentId
import java.time.Instant

/**
 * The item leaves the live bag at once, and lies on the ground only after the database moved it there, so a drop can
 * never copy an item. Both halves have to take the same thing.
 */
class DropItemHandlerTest {

  private val world = testWorld()
  private val inventoryService = mockk<InventoryService>()
  private val spawner = mockk<LootItemEntitySpawner>(relaxed = true)
  private val groundItems = mockk<LootItemEntityPersister>(relaxed = true)

  /** Holds the submitted job instead of running it, so the test decides when the database answers. */
  private var pending: (() -> Unit)? = null
  private val executor = mockk<AsyncJobExecutor>().also {
    every { it.submit(MASTER_ID, any()) } answers { pending = secondArg() }
  }

  private val arrows = Inventory.Item(itemId = ARROW, amount = 10)

  private val entity = world.createEntity { id ->
    add(id, Position(5, 5, 0))
    add(id, Inventory(mutableListOf(arrows)))
    add(id, Equipment(availableSlotMask = EquipmentSlots.ALL))
  }

  private val connections = ConnectionInfoService().also {
    it.activateSession(ACCOUNT_ID, masterId = MASTER_ID, masterEntityId = entity)
  }

  private val itemTemplates = mockk<ItemTemplateRegistry> { every { isBound(any()) } returns false }
  private val outMessages = mockk<OutMessageProcessor>(relaxed = true)

  private val sut = DropItemHandler(
    DropSave(inventoryService, groundItems), spawner, connections, DeadActionGuard(), executor, world, itemTemplates,
    outMessages, SequentialEntityIdGenerator(start = GROUND_ITEM),
  )

  private val drop = DropItemCMSG(playerId = ACCOUNT_ID, playerItemId = arrows.playerItemId, amount = 4)

  @Test
  fun `the handler only queues the drop, the database is not touched on its thread`() {
    sut.handle(world, drop)

    assertNotNull(pending)
    verify(exactly = 0) { inventoryService.removeNamedFromOwner(any(), any(), any(), any(), any(), any()) }
    verifyNothingSpawned()
  }

  @Test
  fun `what is dropped leaves the bag at once, so nothing else can wear or spend it`() {
    val inventory = world.get(entity, Inventory::class)!!
    inventory.addItem(Inventory.Item(SWORD, amount = 1, uniqueId = 77L, stackable = false))

    sut.handle(world, drop)
    sut.handle(world, DropItemCMSG(ACCOUNT_ID, playerItemId = 77L, amount = 1))

    assertEquals(6, inventory.getItem(ARROW.toInt())?.amount)
    assertNull(inventory.byPlayerItemId(77L))
  }

  @Test
  fun `a bound item stays in the bag and the player is told why`() {
    every { itemTemplates.isBound(ARROW) } returns true

    sut.handle(world, drop)

    assertNull(pending)
    verify { outMessages.sendToPlayer(ACCOUNT_ID, OperationErrorSMSG(OpError.ITEM_BOUND)) }
  }

  /** The live bag showed more than the database holds, so giving it back would bring back an item that is not there. */
  @Test
  fun `a drop the database does not hold spawns nothing and stays out of the bag`() {
    every { inventoryService.removeNamedFromOwner(MASTER_ID, null, ARROW, 4, 0L, null) } returns null

    sut.handle(world, drop)
    pending!!.invoke()

    verifyNothingSpawned()
    verify(exactly = 0) { groundItems.persist(any(), any()) }
    assertEquals(6, world.get(entity, Inventory::class)!!.getItem(ARROW.toInt())?.amount)
  }

  @Test
  fun `a drop that is rolled back spawns nothing and goes back into the bag`() {
    every { inventoryService.removeNamedFromOwner(MASTER_ID, null, ARROW, 4, 0L, null) } returns
      ItemContainer.RemovedItem(uniqueId = 0L, instance = null)
    every { groundItems.persist(any(), any()) } throws IllegalStateException("no database")

    sut.handle(world, drop)
    pending!!.invoke()

    verifyNothingSpawned()
    assertEquals(10, world.get(entity, Inventory::class)!!.getItem(ARROW.toInt())?.amount)
  }

  @Test
  fun `the row on the ground is written with the removal, and the item lies there under its id`() {
    every { inventoryService.removeNamedFromOwner(MASTER_ID, null, ARROW, 4, 0L, null) } returns
      ItemContainer.RemovedItem(uniqueId = 0L, instance = null)

    sut.handle(world, drop)
    pending!!.invoke()

    verify {
      groundItems.persist(
        match { rows ->
          val row = rows.single() as LootSnapshot
          Triple(row.entityId, row.itemId, row.amount) == Triple(GROUND_ITEM, ARROW, 4)
        },
        any(),
      )
    }
    verify {
      spawner.spawnLootItem(
        world, itemId = ARROW, amount = 4, pos = any(), uniqueId = 0L, entityId = GROUND_ITEM, isRehydrated = false
      )
    }
  }

  @Test
  fun `a confirmed removal leaves the bag and lands on the ground`() {
    every { inventoryService.removeNamedFromOwner(MASTER_ID, null, ARROW, 4, 0L, null) } returns
      ItemContainer.RemovedItem(uniqueId = 0L, instance = null)

    sut.handle(world, drop)
    pending!!.invoke()

    assertEquals(6, world.get(entity, Inventory::class)!!.getItem(ARROW.toInt())?.amount)
    verify {
      spawner.spawnLootItem(
        world, itemId = ARROW, amount = 4, pos = any(), uniqueId = 0L, entityId = any(), isRehydrated = false
      )
    }
  }

  @Test
  fun `a bestia drops from its own container`() {
    val bestiaArrows = Inventory.Item(itemId = ARROW, amount = 10)
    val bestia = world.createEntity { id ->
      add(id, Position(5, 5, 0))
      add(id, Inventory(mutableListOf(bestiaArrows)))
    }
    connections.registerPlayerBestiaEntity(ACCOUNT_ID, MASTER_ID, PLAYER_BESTIA_ID, bestia)
    connections.activateEntity(ACCOUNT_ID, bestia)
    every { inventoryService.removeNamedFromOwner(MASTER_ID, PLAYER_BESTIA_ID, ARROW, 4, 0L, null) } returns
      ItemContainer.RemovedItem(uniqueId = 0L, instance = null)

    sut.handle(world, drop.copy(playerItemId = bestiaArrows.playerItemId))
    pending!!.invoke()

    assertEquals(6, world.get(bestia, Inventory::class)!!.getItem(ARROW.toInt())?.amount)
  }

  @Test
  fun `more than the bag holds is refused before anything is queued`() {
    sut.handle(world, drop.copy(amount = 11))

    assertNull(pending)
  }

  /** Two copies of one template can differ, so the one the player dragged is the one that leaves. */
  @Test
  fun `a named copy is dropped by its own id`() {
    every { inventoryService.removeNamedFromOwner(MASTER_ID, null, SWORD, 1, 77L, null) } returns
      ItemContainer.RemovedItem(uniqueId = 77L, instance = null)
    val inventory = world.get(entity, Inventory::class)!!
    inventory.addItem(Inventory.Item(SWORD, amount = 1, uniqueId = 77L, stackable = false))
    inventory.addItem(Inventory.Item(SWORD, amount = 1, uniqueId = 78L, stackable = false))

    sut.handle(world, DropItemCMSG(ACCOUNT_ID, playerItemId = 77L, amount = 1))
    pending!!.invoke()

    assertEquals(listOf(78L), inventory.getItems().filter { it.itemId == SWORD }.map { it.uniqueId })
    verify {
      spawner.spawnLootItem(
        world, itemId = SWORD, amount = 1, pos = any(), uniqueId = 77L, entityId = any(), isRehydrated = false
      )
    }
  }

  @Test
  fun `a dropped copy carries its enchantments onto the ground`() {
    every { inventoryService.removeNamedFromOwner(MASTER_ID, null, SWORD, 1, 77L, null) } returns
      ItemContainer.RemovedItem(uniqueId = 77L, instance = null)
    val endow = ActiveItemEnchantment(
      ItemEnchantmentId.ENDOWED_WEAPON, strength = 64, value = 3, endsAt = Instant.now().plusSeconds(60), level = 1
    )
    world.get(entity, Inventory::class)!!
      .addItem(Inventory.Item(SWORD, amount = 1, uniqueId = 77L, stackable = false, enchantments = listOf(endow)))

    sut.handle(world, DropItemCMSG(ACCOUNT_ID, playerItemId = 77L, amount = 1))
    pending!!.invoke()

    verify {
      spawner.spawnLootItem(
        world, itemId = SWORD, amount = 1, pos = any(), uniqueId = 77L, entityId = any(), enchantments = listOf(endow),
        isRehydrated = false,
      )
    }
  }

  /** Worn a moment ago, so the database still has it free: only the live Equipment knows it is worn. */
  @Test
  fun `worn gear is never dropped`() {
    world.get(entity, Inventory::class)!!.addItem(Inventory.Item(SWORD, amount = 1, uniqueId = 77L, stackable = false))
    world.get(entity, Equipment::class)!!
      .equip(EquipmentSlot.RIGHT_HAND, Equipment.EquippedItem(itemId = SWORD, uniqueId = 77L))

    sut.handle(world, DropItemCMSG(ACCOUNT_ID, playerItemId = 77L, amount = 1))

    assertNull(pending)
  }

  @Test
  fun `a dead master drops nothing`() {
    world.add(entity, Dead())

    sut.handle(world, drop)

    assertNull(pending)
  }

  private fun verifyNothingSpawned() {
    verify(exactly = 0) {
      spawner.spawnLootItem(any(), any(), any(), any(), any(), any(), enchantments = any(), isRehydrated = any())
    }
  }

  private companion object {
    const val GROUND_ITEM = 5_000L
    const val ACCOUNT_ID = 1L
    const val MASTER_ID = 9L
    const val PLAYER_BESTIA_ID = 21L
    const val ARROW = 40L
    const val SWORD = 11L
  }
}
