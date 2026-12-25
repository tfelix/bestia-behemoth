package net.bestia.zone.artificer.harvester

import io.mockk.every
import io.mockk.mockk
import net.bestia.zone.ai.domain.bestia.OpenDevice
import net.bestia.zone.ai.domain.bestia.WorkArea
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.item.ecs.CarryCapacity
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.item.ecs.ObtainItemIntent.CreateItemsIntent
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.prop.PlayerStructureRegistry
import net.bestia.zone.prop.StructureEntry
import net.bestia.zone.prop.device.DeviceBag
import net.bestia.zone.prop.device.DeviceStateSender
import net.bestia.zone.world.mana.ManaConcentrationService
import java.util.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HarvesterTendingTest {

  private val config = HarvesterConfig()
  private val items = mockk<ItemTemplateRegistry> {
    HarvesterGrowth.CRYSTALS.forEachIndexed { tier, name -> every { idOf(name) } returns CRYSTAL + tier }
    every { idOf("mana_essence") } returns ESSENCE
    every { idOf("pure_mana_essence") } returns ESSENCE + 1
    every { idOf("mana_concentrate") } returns ESSENCE + 2
    every { identifierOf(any()) } returns "mana_essence"
    every { weightOf(any()) } returns 2
  }
  private val mana = mockk<ManaConcentrationService>(relaxed = true) {
    every { densityAt(any()) } returns 0.65
  }
  private val entries = mutableListOf<StructureEntry>()
  private val structures = mockk<PlayerStructureRegistry> {
    every { ofOwner(any()) } answers { entries.filter { it.ownerMasterId == firstArg<Long>() } }
    every { of(any()) } answers { entries.firstOrNull { it.id == firstArg<Long>() } }
  }
  private val harvesters = Harvesters(mockk(relaxed = true), mockk(relaxed = true))
  private val growth = HarvesterGrowth(config)
  private val never = object : Random() {
    override fun nextDouble() = 0.999
  }
  private val work = HarvesterWork(harvesters, growth, config, mana, items, never)
  private val bag = DeviceBag(items, mockk(relaxed = true), mockk(relaxed = true))
  private val device = HarvesterDevice(harvesters, work, config, bag, mockk(relaxed = true))
  private val tending = HarvesterTending(structures, harvesters, work, config, bag, device, DeviceStateSender(mockk(relaxed = true)))

  private val world = testWorld()
  private val area = WorkArea(Vec3L(0, 0, 0), 30)

  private fun tender(at: Vec3L = Vec3L(0, 0, 0), carrying: Int = 0) = world.createEntity { id ->
    add(id, OwnedBestia(masterId = MASTER, playerBestiaId = 1L))
    add(id, Position(at.x, at.y, at.z))
    add(id, Inventory(if (carrying > 0) mutableListOf(Inventory.Item(ESSENCE, carrying, weight = 2)) else mutableListOf()))
    add(id, CarryCapacity(0, 500))
  }

  private fun harvesterAt(structureId: Long, at: Vec3L, owner: Long = MASTER, state: Harvester = Harvester(structureId)) {
    entries += StructureEntry(structureId, StaticEntityKind.MANA_HARVESTER, owner, ownerAccountId = null, at, yaw = 0f)
    harvesters.put(state)
  }

  private fun chestWith(essence: Int) = Inventory(mutableListOf(Inventory.Item(ESSENCE, essence, weight = 2)))

  @Test
  fun `it offers a harvester with crystals waiting, and one that wants a load the chest can give`() {
    val id = tender()
    harvesterAt(1, Vec3L(5, 0, 0), state = Harvester(1, tray = mapOf(CRYSTAL to 2)))
    harvesterAt(2, Vec3L(10, 0, 0))

    val open = tending.needingCareIn(world, id, area, chestWith(30))

    assertEquals(listOf(1L, 2L), open.map { it.structureId })
    assertTrue(open[0].hasOutput)
    assertEquals(mapOf(ESSENCE to config.inputCapacity), open[1].fetch)
  }

  @Test
  fun `it leaves alone a harvester with more than half a load, another master's, and one outside its area`() {
    val id = tender()
    harvesterAt(1, Vec3L(5, 0, 0), state = Harvester(1, seedItemId = ESSENCE, seedAmount = 15))
    harvesterAt(2, Vec3L(6, 0, 0), owner = 99L)
    harvesterAt(3, Vec3L(200, 0, 0))

    assertTrue(tending.needingCareIn(world, id, area, chestWith(30)).isEmpty())
  }

  @Test
  fun `what the bag already carries is not fetched twice`() {
    val id = tender(carrying = 8)
    harvesterAt(1, Vec3L(5, 0, 0))

    val open = tending.needingCareIn(world, id, area, chestWith(30)).single()

    assertEquals(mapOf(ESSENCE to config.inputCapacity - 8), open.fetch)
  }

  @Test
  fun `at the harvester it takes the crystals into its bag and loads the dust it carries`() {
    val id = tender(carrying = 12)
    harvesterAt(1, Vec3L(2, 0, 0), state = Harvester(1, tray = mapOf(CRYSTAL to 3)))

    assertTrue(tending.tend(world, id, OpenDevice(1, Vec3L(2, 0, 0), emptyMap(), hasOutput = true)))

    assertEquals(listOf(CRYSTAL to 3), world.get(id, CreateItemsIntent::class)!!.grants.map { it.itemId to it.amount })
    assertEquals(0, bag.count(world, id, ESSENCE))
    val after = harvesters.of(1)
    assertTrue(after.tray.isEmpty())
    assertTrue(after.isGrowing, "the dust it loaded started a crystal")
    assertEquals(11, after.seedAmount)
  }

  @Test
  fun `it does nothing from afar`() {
    val id = tender(at = Vec3L(20, 0, 0), carrying = 12)
    harvesterAt(1, Vec3L(2, 0, 0), state = Harvester(1, tray = mapOf(CRYSTAL to 3)))

    assertFalse(tending.tend(world, id, OpenDevice(1, Vec3L(2, 0, 0), emptyMap(), hasOutput = true)))
    assertEquals(12, bag.count(world, id, ESSENCE))
  }

  private companion object {
    const val MASTER = 7L
    const val ESSENCE = 247L
    const val CRYSTAL = 900L
  }
}
