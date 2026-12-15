package net.bestia.zone.ai.ecs

import io.mockk.mockk
import net.bestia.zone.ai.domain.bestia.BestiaDomain
import net.bestia.zone.ai.domain.bestia.OpenRepair
import net.bestia.zone.ai.profile.AiConfig
import net.bestia.zone.ai.profile.BestiaJob
import net.bestia.zone.bestia.diary.BestiaHappened
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.item.ecs.CarryCapacity
import net.bestia.zone.prop.StructureEntry
import net.bestia.zone.prop.ecs.construction.Building
import net.bestia.zone.prop.ecs.construction.ConstructionSite
import net.bestia.zone.prop.ecs.construction.ConstructionSystem
import net.bestia.zone.util.EntityId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/** A bestia under BUILD orders working on its master's construction sites in its area. */
class BuilderTest {

  private lateinit var ai: AiPipelineFixture

  private val home = Vec3L(0, 0, 0)

  @BeforeEach
  fun setup() {
    ai = AiPipelineFixture()
  }

  private fun builder(job: BestiaJob = BestiaJob.BUILD, fallback: BestiaJob? = null): EntityId {
    val id = ai.spawnMob("passive_wanderer", home, orders = AiConfig(job, fallbackJob = fallback))
    ai.world.add(id, OwnedBestia(masterId = MASTER, playerBestiaId = id))
    return id
  }

  private fun site(structureId: Long, at: Vec3L, masterId: Long = MASTER, seconds: Float = 600f): EntityId {
    ai.structures.add(
      StructureEntry(
        structureId, StaticEntityKind.WORKBENCH, masterId, ownerAccountId = null, at, yaw = 0f,
        totalBuildSeconds = seconds, remainingBuildSeconds = seconds,
      )
    )
    return ai.world.createEntity { id ->
      ai.world.add(id, Position.fromVec3(at))
      ai.world.add(id, ConstructionSite(StaticEntityKind.WORKBENCH, masterId, structureId, yaw = 0f, totalSeconds = seconds))
    }
  }

  private fun siteOf(id: EntityId): EntityId? = ai.world.get(id, Building::class)?.siteEntityId

  @Test
  fun `a builder walks to its master's site and works on it`() {
    val id = builder()
    val site = site(1, Vec3L(8, 0, 0))

    ai.tickUntil(describe = { "it never built, standing at ${ai.positionOf(id)}" }) { siteOf(id) == site }

    assertEquals("Build", ai.goalNameOf(id))
  }

  @Test
  fun `the work it puts in raises the site`() {
    ai.world.registerSystems(listOf(ConstructionSystem(mockk(relaxed = true), mockk(relaxed = true), ai.propKinds, emptyList())))
    val id = builder()
    val site = site(1, Vec3L(4, 0, 0))
    ai.tickUntil { siteOf(id) == site }

    ai.tick(times = 20 * 5)

    val raised = ai.world.getOrThrow(site, ConstructionSite::class)
    assertTrue(raised.remainingSeconds < raised.totalSeconds, "no work went into the site")
  }

  @Test
  fun `it takes the nearest site first and leaves another master's alone`() {
    val id = builder()
    site(1, Vec3L(4, 0, 0), masterId = 2L)
    val far = site(2, Vec3L(9, 0, 0))
    val near = site(3, Vec3L(6, 0, 0))

    ai.tickUntil(describe = { "it worked on ${siteOf(id)}" }) { siteOf(id) != null }

    assertEquals(near, siteOf(id))
    assertNotEquals(far, siteOf(id))
  }

  @Test
  fun `a finished site goes into the diary once, and the builder moves on`() {
    val id = builder()
    val first = site(1, Vec3L(4, 0, 0))
    val second = site(2, Vec3L(-6, 0, 0))
    ai.tickUntil { siteOf(id) == first }

    finish(first, structureId = 1)

    ai.tickUntil(describe = { "it never moved on, works on ${siteOf(id)}" }) { siteOf(id) == second }
    assertEquals(listOf("WORKBENCH"), ai.told.filter { it.kind == BestiaHappened.Kind.BUILT }.map { it.place })
  }

  @Test
  fun `a gatherer builds once nothing is left to gather`() {
    val id = builder(job = BestiaJob.GATHER, fallback = BestiaJob.BUILD)
    val site = site(1, Vec3L(5, 0, 0))

    ai.tickUntil(describe = { "the fallback never built" }) { siteOf(id) == site }
  }

  @Test
  fun `with no site left it repairs its master's damaged building`() {
    val id = builder()
    val shed = OpenRepair(structureId = 5, targetEntityId = 999, position = Vec3L(6, 0, 0))
    ai.damagedBuildings += shed

    ai.tickUntil(describe = { "it never repaired, standing at ${ai.positionOf(id)}" }) { ai.repairing[id] == shed }
    assertTrue(ai.positionOf(id).distance(shed.position) <= 2, "it repaired from afar")
  }

  @Test
  fun `it fetches what a repair needs from its chest first`() {
    val id = builder()
    ai.world.add(id, Inventory(mutableListOf()))
    ai.world.add(id, CarryCapacity(0, 50))
    val chest = ai.spawnChest(Vec3L(-6, 0, 0), structureId = 40, masterId = MASTER)
    ai.world.getOrThrow(chest, Inventory::class).addItem(Inventory.Item(PLANK, 10, weight = 1))
    val shed = OpenRepair(structureId = 5, targetEntityId = 999, position = Vec3L(6, 0, 0), needs = mapOf(PLANK to 3))
    ai.damagedBuildings += shed

    ai.tickUntil(describe = { "it never repaired, standing at ${ai.positionOf(id)}" }) { ai.repairing[id] == shed }

    assertEquals(7, ai.world.getOrThrow(chest, Inventory::class).getItems().sumOf { it.amount })
  }

  @Test
  fun `a site comes before a repair`() {
    val id = builder()
    ai.damagedBuildings += OpenRepair(structureId = 5, targetEntityId = 999, position = Vec3L(3, 0, 0))
    val site = site(1, Vec3L(8, 0, 0))

    ai.tickUntil { siteOf(id) == site }

    assertEquals(null, ai.repairing[id])
  }

  @Test
  fun `without materials it looks past the building rather than try again and again`() {
    ai.hasRepairMaterials = false
    val id = builder()
    ai.damagedBuildings += OpenRepair(structureId = 5, targetEntityId = 999, position = Vec3L(4, 0, 0))

    ai.tickUntil(describe = { "it never gave up" }) { ai.beliefOf(id, BestiaDomain.GIVEN_UP_REPAIRS)?.contains(5L) == true }
    ai.tick(times = 20 * 5)

    assertNotEquals("Build", ai.goalNameOf(id))
  }

  /** As `PlayerStructureService.completeConstruction` leaves things: the site gone, the row standing. */
  private fun finish(site: EntityId, structureId: Long) {
    ai.world.destroy(site)
    ai.structures.replaceAll { if (it.id == structureId) it.copy(totalBuildSeconds = 0f, remainingBuildSeconds = 0f) else it }
  }

  private companion object {
    const val MASTER = 7L
    const val PLANK = 108L
  }
}
