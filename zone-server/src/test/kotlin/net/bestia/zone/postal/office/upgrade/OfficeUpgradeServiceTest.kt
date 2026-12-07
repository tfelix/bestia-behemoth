package net.bestia.zone.postal.office.upgrade

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.entity.ecs.PlayerStructureIdentity
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.prop.PlayerStructureRegistry
import net.bestia.zone.prop.StructureEntry
import net.bestia.zone.settlement.Town
import net.bestia.zone.settlement.TownGrowth
import net.bestia.zone.settlement.TownLevel
import net.bestia.zone.settlement.TownLevels
import net.bestia.zone.settlement.TownRegistry
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class OfficeUpgradeServiceTest {

  private val at = Vec3L(10, 10, 0)
  private val world = testWorld()
  private var entry = StructureEntry(OFFICE, StaticEntityKind.POST_OFFICE, 1L, null, at, 0f)
  private val structures = mockk<PlayerStructureRegistry>(relaxed = true) { every { of(OFFICE) } answers { entry } }
  private val town = mockk<Town> { every { size } returns TownGrowth.Size(20.0, 500.0) }
  private val towns = mockk<TownRegistry> { every { standingAt(at) } returns town }
  private val levels = TownLevels().also { it.onFunding { TownLevel.TOWN } }
  private val templates = mockk<ItemTemplateRegistry> {
    every { idOf(any()) } answers { IDS[firstArg()] }
  }

  private val service = OfficeUpgradeService(
    structures, towns, levels, templates, mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true),
    mockk(relaxed = true), mockk(relaxed = true),
  )

  private val office = world.createEntity { id -> add(id, PlayerStructureIdentity(OFFICE, null, 1L)) }

  @Test
  fun `a village cannot raise its office to level 2`() {
    levels.onFunding { TownLevel.VILLAGE }

    assertEquals(OpError.TOWN_LEVEL_TOO_LOW, service.toggle(world, worker(), office))
  }

  @Test
  fun `what the bag holds is paid in, and the work waits for the rest`() {
    val worker = worker(Inventory.Item(IDS.getValue("log"), 25))

    assertNull(service.toggle(world, worker, office))

    verify { structures.setUpgrade(OFFICE, 0, mapOf(IDS.getValue("log") to 25), 0f) }
    assertNull(world.get(worker, Upgrading::class))
  }

  @Test
  fun `an empty bag is told what is missing`() {
    assertEquals(OpError.REPAIR_NEEDS_MATERIALS, service.toggle(world, worker(), office))
  }

  @Test
  fun `once everything is in, the worker works on it`() {
    entry = entry.copy(upgradeHeld = fullStep())

    val worker = worker()

    assertNull(service.toggle(world, worker, office))

    assertEquals(office, world.get(worker, Upgrading::class)?.officeEntityId)
  }

  @Test
  fun `the office rises a level once the work is done`() {
    entry = entry.copy(upgradeHeld = fullStep(), upgradeWorkSeconds = 3_590f)

    service.work(entry, 20f, store = false)

    verify { structures.setUpgrade(OFFICE, 1, emptyMap(), 0f) }
  }

  private fun fullStep(): Map<Long, Int> {
    return OfficeUpgrades.next(0)!!.materials.mapKeys { IDS.getValue(it.key) }
  }

  private fun worker(vararg items: Inventory.Item): Long {
    return world.createEntity { id ->
      add(id, Position.fromVec3(at))
      add(id, Inventory(items.toMutableList()))
    }
  }

  private companion object {
    const val OFFICE = 42L
    val IDS = mapOf(
      "log" to 59L, "loose_stone" to 116L, "iron_ingot" to 9L, "copper_ingot" to 206L, "glass" to 231L,
      "gold_coin" to 43L,
    )
  }
}
