package net.bestia.zone.item.net

import io.mockk.every
import io.mockk.mockk
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.entity.ecs.DeadActionGuard
import net.bestia.zone.item.container.InventoryService
import net.bestia.zone.item.ecs.Equipment
import net.bestia.zone.item.ecs.EquipmentChanges
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.item.equip.EquipmentService
import net.bestia.zone.item.equip.EquipmentSlot
import net.bestia.zone.item.equip.EquipmentSlots
import net.bestia.zone.item.equip.ThrowingHands
import net.bestia.zone.item.material.ItemMaterial
import net.bestia.zone.item.persistence.Item
import net.bestia.zone.item.persistence.ItemRepository
import net.bestia.zone.item.stat.ItemStatCatalog
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.session.ConnectionInfoService
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class EquipItemHandlerTest {

  private val world = testWorld()
  private val sessions = ConnectionInfoService()
  private val inventoryService = mockk<InventoryService>(relaxed = true)
  private val templates = ItemTemplateRegistry(mockk<ItemRepository> { every { findAll() } returns listOf(SWORD) })

  private val pending = mutableListOf<() -> Unit>()
  private val jobs = mockk<AsyncJobExecutor> {
    every { submit(MASTER_ID, any()) } answers { pending += secondArg<() -> Unit>() }
  }

  private val bag = Inventory(mutableListOf(heldSword(FIRST), heldSword(SECOND)))
  private val equipment = Equipment(availableSlotMask = EquipmentSlots.ALL)
  private val master = world.createEntity { id ->
    add(id, bag)
    add(id, equipment)
  }

  private val sut = EquipItemHandler(
    itemTemplates = templates,
    equipmentService = mockk<EquipmentService> {
      every { checkEquip(any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } returns null
    },
    equipmentChanges = EquipmentChanges(templates),
    noviceGate = mockk(relaxed = true),
    connectionInfoService = sessions,
    inventoryService = inventoryService,
    asyncJobExecutor = jobs,
    outMessageProcessor = mockk(relaxed = true),
    deadActionGuard = DeadActionGuard(),
    itemStats = ItemStatCatalog(),
    skillIds = mockk(relaxed = true),
    throwingHands = ThrowingHands(templates),
    worldView = world,
  ).also { sessions.activateSession(ACCOUNT, MASTER_ID, master) }

  private fun equip(uniqueId: Long) {
    sut.handle(world, EquipItemCMSG(ACCOUNT, playerItemId = uniqueId, slot = EquipmentSlot.RIGHT_HAND))
  }

  private fun theDatabaseSays(uniqueId: Long, mayWear: Boolean) {
    every { inventoryService.equip(MASTER_ID, any(), SWORD.id, uniqueId, EquipmentSlot.RIGHT_HAND) } returns mayWear
  }

  private fun wornId(): Long? {
    return equipment.get(EquipmentSlot.RIGHT_HAND)?.uniqueId
  }

  @Test
  fun `an item the database gave away meanwhile comes off again`() {
    theDatabaseSays(FIRST, mayWear = false)

    equip(FIRST)
    assertEquals(FIRST, wornId())
    pending.forEach { it() }

    assertNull(wornId())
    assertEquals(false, bag.byPlayerItemId(FIRST)?.equipped)
  }

  @Test
  fun `an item the database lets them wear stays on`() {
    theDatabaseSays(FIRST, mayWear = true)

    equip(FIRST)
    pending.forEach { it() }

    assertEquals(FIRST, wornId())
  }

  @Test
  fun `a late refusal leaves what is worn by then alone`() {
    theDatabaseSays(FIRST, mayWear = false)
    theDatabaseSays(SECOND, mayWear = true)

    equip(FIRST)
    equip(SECOND)
    pending.forEach { it() }

    assertEquals(SECOND, wornId())
  }

  private companion object {
    const val ACCOUNT = 1L
    const val MASTER_ID = 2L
    const val FIRST = 3L
    const val SECOND = 4L
    val SWORD = Item(
      id = 11L,
      identifier = "sword",
      weight = 10,
      type = Item.ItemType.EQUIP,
      stackable = false,
      equipSlot = EquipmentSlot.RIGHT_HAND,
      material = ItemMaterial.METAL,
    )

    fun heldSword(uniqueId: Long): Inventory.Item {
      return Inventory.Item(SWORD.id, amount = 1, uniqueId = uniqueId, stackable = false)
    }
  }
}
