package net.bestia.zone.artificer.harvester

import io.mockk.every
import io.mockk.mockk
import net.bestia.protocol.OperationErrorProto.OpError
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.item.container.InventoryService
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.item.ecs.CarryCapacity
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.prop.StructureEntry
import net.bestia.zone.prop.device.DeviceBag
import net.bestia.zone.world.mana.ManaConcentrationService
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Dust goes into the harvester at once, and stays there only when the database took it from the bag, too. */
class HarvesterPaymentTest {

  private val config = HarvesterConfig()
  private val items = mockk<ItemTemplateRegistry> {
    HarvesterGrowth.CRYSTALS.forEachIndexed { tier, name -> every { idOf(name) } returns 900L + tier }
    HarvesterGrowth.SEEDS.forEachIndexed { i, name -> every { idOf(name) } returns DUST + i }
    every { weightOf(any()) } returns 2
  }
  private val mana = mockk<ManaConcentrationService>(relaxed = true) { every { densityAt(any()) } returns 0.65 }
  private val inventoryService = mockk<InventoryService>()
  private val pending = mutableListOf<() -> Unit>()
  private val jobs = mockk<AsyncJobExecutor> { every { submit(MASTER, any()) } answers { pending += secondArg<() -> Unit>() } }

  private val harvesters = Harvesters(mockk(relaxed = true), mockk(relaxed = true))
  private val work = HarvesterWork(harvesters, HarvesterGrowth(config), config, mana, items)
  private val device = HarvesterDevice(harvesters, work, config, DeviceBag(items, inventoryService, jobs), mockk(relaxed = true))
  private val entry = StructureEntry(HARVESTER, StaticEntityKind.MANA_HARVESTER, MASTER, ownerAccountId = null, Vec3L(0, 0, 0), yaw = 0f)

  private val world = testWorld()
  private val owner = world.createEntity { id ->
    add(id, Master(MASTER, "Artificer"))
    add(id, Inventory(mutableListOf(Inventory.Item(DUST, 10, weight = 2))))
    add(id, CarryCapacity(0, 500))
  }

  @Test
  fun `dust the database does not hold leaves the harvester again, and the crystal it started with it`() {
    every { inventoryService.consumeAll(MASTER, any(), null) } returns false
    load(6)
    assertTrue(harvesters.of(HARVESTER).isGrowing)

    settlePayments()

    val after = harvesters.of(HARVESTER)
    assertFalse(after.isGrowing)
    assertEquals(0L to 0, after.seedItemId to after.seedAmount)
    assertEquals(4, dustInBag())
  }

  @Test
  fun `dust of a rolled back payment goes back into the bag`() {
    every { inventoryService.consumeAll(MASTER, any(), null) } throws IllegalStateException("no database")
    load(6)

    settlePayments()

    assertEquals(0, harvesters.of(HARVESTER).seedAmount)
    assertEquals(10, dustInBag())
  }

  @Test
  fun `a refused load leaves the dust that was there before`() {
    harvesters.put(Harvester(HARVESTER, seedItemId = DUST, seedAmount = 5))
    every { inventoryService.consumeAll(MASTER, any(), null) } returns false
    load(3)

    settlePayments()

    // One of the five became the crystal that grows.
    assertEquals(4, harvesters.of(HARVESTER).seedAmount)
    assertTrue(harvesters.of(HARVESTER).isGrowing)
  }

  @Test
  fun `dust comes out again only once it is paid for`() {
    every { inventoryService.consumeAll(MASTER, any(), null) } returns true
    load(6)

    assertEquals(OpError.DEVICE_NOT_POSSIBLE, device.takeInput(world, owner, entry, input = 0))
    settlePayments()

    assertNull(device.takeInput(world, owner, entry, input = 0))
  }

  private fun load(amount: Int) {
    assertNull(device.load(world, owner, entry, input = 0, itemId = DUST, amount = amount, uniqueId = 0L))
  }

  private fun settlePayments() {
    pending.forEach { it() }
    pending.clear()
    world.tick(0f)
  }

  private fun dustInBag(): Int {
    return world.get(owner, Inventory::class)!!.getItems().sumOf { it.amount }
  }

  private companion object {
    const val MASTER = 7L
    const val HARVESTER = 1L
    const val DUST = 247L
  }
}
