package net.bestia.zone.item.net

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.zone.battle.Element
import net.bestia.zone.battle.ecs.status.IsStatusValueDirty
import net.bestia.zone.battle.gear.WeaponType
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.entity.ecs.DeadActionGuard
import net.bestia.zone.item.container.InventoryService
import net.bestia.zone.item.ecs.Equipment
import net.bestia.zone.item.ecs.EquipmentChanges
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.battle.ammo.AmmoType
import net.bestia.zone.item.equip.EquipmentSlot
import net.bestia.zone.item.equip.EquipmentSlots
import net.bestia.zone.item.equip.ThrowingHands
import net.bestia.zone.item.material.ItemMaterial
import net.bestia.zone.item.persistence.Item
import net.bestia.zone.item.persistence.ItemRepository
import net.bestia.zone.message.OperationErrorSMSG
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.session.ConnectionInfoService
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SetQuiverHandlerTest {

  private val world = testWorld()
  private val sessions = ConnectionInfoService()
  private val inventoryService = mockk<InventoryService>(relaxed = true)
  private val outMessages = mockk<OutMessageProcessor>(relaxed = true)
  private val asyncJobs = mockk<AsyncJobExecutor> {
    every { submit(any(), any()) } answers { secondArg<() -> Unit>().invoke() }
  }
  private val itemRepository = mockk<ItemRepository> {
    every { findAll() } returns listOf(ARROW, FIRE_ARROW, SWORD, KNIFE, BUCKLER)
  }
  private val templates = ItemTemplateRegistry(itemRepository)
  private val equipmentChanges = EquipmentChanges(templates)

  private val handler = SetQuiverHandler(
    connectionInfoService = sessions,
    templates = templates,
    inventoryService = inventoryService,
    asyncJobExecutor = asyncJobs,
    outMessageProcessor = outMessages,
    deadActionGuard = DeadActionGuard(),
    equipmentChanges = equipmentChanges,
    throwingHands = ThrowingHands(templates),
  )

  private var master = 0L

  @BeforeEach
  fun setUp() {
    master = world.createEntity { id ->
      add(id, Equipment(availableSlotMask = EquipmentSlots.ALL))
      add(
        id,
        Inventory(
          mutableListOf(
            Inventory.Item(SWORD.id, amount = 1, uniqueId = 3L, stackable = false),
            Inventory.Item(BUCKLER.id, amount = 1, uniqueId = 4L, stackable = false),
            Inventory.Item(KNIFE.id, amount = 20),
          )
        )
      )
    }
    sessions.activateSession(ACCOUNT, MASTER_ID, master)
  }

  @Test
  fun `points the quiver at ammo in the given order and persists it`() {
    handler.handle(world, SetQuiverCMSG(ACCOUNT, listOf(FIRE_ARROW.id, ARROW.id)))

    assertEquals(listOf(FIRE_ARROW.id, ARROW.id), quiver())
    verify { inventoryService.setQuiver(MASTER_ID, null, listOf(FIRE_ARROW.id, ARROW.id)) }
  }

  @Test
  fun `refuses anything that is not ammo`() {
    handler.handle(world, SetQuiverCMSG(ACCOUNT, listOf(ARROW.id)))

    handler.handle(world, SetQuiverCMSG(ACCOUNT, listOf(ARROW.id, SWORD.id)))

    assertEquals(listOf(ARROW.id), quiver())
    verify { outMessages.sendToPlayer(ACCOUNT, OperationErrorSMSG(OpError.EQUIP_NOT_ALLOWED)) }
    verify(exactly = 1) { inventoryService.setQuiver(any(), any(), any()) }
  }

  @Test
  fun `refuses more entries than the quiver holds, and repeats`() {
    handler.handle(world, SetQuiverCMSG(ACCOUNT, List(Equipment.QUIVER_SIZE + 1) { ARROW.id + it * 1000 }))
    handler.handle(world, SetQuiverCMSG(ACCOUNT, listOf(ARROW.id, ARROW.id)))

    assertEquals(emptyList(), quiver())
    verify(exactly = 0) { inventoryService.setQuiver(any(), any(), any()) }
  }

  @Test
  fun `an empty list clears the quiver`() {
    handler.handle(world, SetQuiverCMSG(ACCOUNT, listOf(ARROW.id)))

    handler.handle(world, SetQuiverCMSG(ACCOUNT, emptyList()))

    assertEquals(emptyList(), quiver())
  }

  @Test
  fun `thrown ammo in the quiver takes the weapon out of the hand, and keeps the shield`() {
    wear(EquipmentSlot.RIGHT_HAND, 3L)
    wear(EquipmentSlot.LEFT_HAND, 4L)

    handler.handle(world, SetQuiverCMSG(ACCOUNT, listOf(KNIFE.id)))

    assertEquals(listOf(KNIFE.id), quiver())
    assertNull(equipment().get(EquipmentSlot.RIGHT_HAND))
    assertNotNull(equipment().get(EquipmentSlot.LEFT_HAND))
    assertTrue(world.has(master, IsStatusValueDirty::class))
    verify { inventoryService.unequip(MASTER_ID, null, EquipmentSlot.RIGHT_HAND) }
    verify(exactly = 0) { inventoryService.unequip(MASTER_ID, null, EquipmentSlot.LEFT_HAND) }
  }

  @Test
  fun `arrows leave the weapon in hand`() {
    wear(EquipmentSlot.RIGHT_HAND, 3L)

    handler.handle(world, SetQuiverCMSG(ACCOUNT, listOf(ARROW.id)))

    assertNotNull(equipment().get(EquipmentSlot.RIGHT_HAND))
    verify(exactly = 0) { inventoryService.unequip(any(), any(), any()) }
  }

  private fun wear(slot: EquipmentSlot, uniqueId: Long) {
    val inventory = world.get(master, Inventory::class)!!
    val held = inventory.getItems().first { it.uniqueId == uniqueId }
    assertNotNull(equipmentChanges.putOn(equipment(), inventory, slot, held, 1))
  }

  private fun equipment(): Equipment = world.get(master, Equipment::class)!!

  private fun quiver(): List<Long> {
    return equipment().getQuiver()
  }

  private companion object {
    const val ACCOUNT = 1L
    const val MASTER_ID = 2L

    val ARROW = ammo(96L, "arrow", Element.NORMAL)
    val FIRE_ARROW = ammo(97L, "fire_arrow", Element.FIRE)
    val KNIFE = Item(
      id = 98L,
      identifier = "throwing_knife",
      weight = 20,
      type = Item.ItemType.AMMO,
      ammoType = AmmoType.THROWN,
      attackRange = 8,
      material = ItemMaterial.METAL
    )
    val SWORD = Item(
      id = 11L,
      identifier = "sword",
      weight = 10,
      type = Item.ItemType.EQUIP,
      equipSlot = EquipmentSlot.RIGHT_HAND,
      weaponType = WeaponType.SWORD,
      material = ItemMaterial.METAL
    )
    val BUCKLER = Item(
      id = 12L,
      identifier = "buckler",
      weight = 10,
      type = Item.ItemType.EQUIP,
      equipSlot = EquipmentSlot.LEFT_HAND,
      material = ItemMaterial.WOOD
    )

    fun ammo(id: Long, identifier: String, element: Element): Item {
      return Item(
        id = id,
        identifier = identifier,
        weight = 1,
        type = Item.ItemType.AMMO,
        ammoType = AmmoType.ARROW,
        element = element,
        material = ItemMaterial.WOOD
      )
    }
  }
}
