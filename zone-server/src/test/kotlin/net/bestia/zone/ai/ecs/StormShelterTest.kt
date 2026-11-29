package net.bestia.zone.ai.ecs

import net.bestia.zone.ai.profile.AiConfig
import net.bestia.zone.ai.profile.BestiaJob
import net.bestia.zone.ai.profile.Courage
import net.bestia.zone.ai.profile.OrderRule
import net.bestia.zone.crafting.station.StationWorkers
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.prop.StructureEntry
import net.bestia.zone.prop.station.QueueEntry
import net.bestia.zone.prop.station.WorkAssignment
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.util.EntityId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/** An owned bestia waiting out a storm, where its courage and rules say so. */
class StormShelterTest {

  private lateinit var ai: AiPipelineFixture

  private val home = Vec3L(0, 0, 0)

  @BeforeEach
  fun setup() {
    ai = AiPipelineFixture()
  }

  private fun bestia(
    courage: Courage = Courage.CAREFUL,
    rules: List<OrderRule> = emptyList(),
    job: BestiaJob = BestiaJob.REST,
  ): EntityId {
    val id = ai.spawnMob("passive_wanderer", home, orders = AiConfig(job, courage, rules = rules))
    ai.world.add(id, OwnedBestia(masterId = MASTER_ID, playerBestiaId = id))
    return id
  }

  private fun assertNeverShelters(id: EntityId, why: String) {
    repeat(20 * 10) {
      ai.tick()
      assertNotEquals(SHELTER, ai.goalNameOf(id), why)
    }
  }

  private fun assertWalksTo(id: EntityId, spot: Vec3L) {
    ai.tickUntil(describe = { "it never reached $spot, stood at ${ai.positionOf(id)}" }) {
      ai.positionOf(id).distance(spot) <= 1
    }
  }

  @Test
  fun `in a storm a careful bestia waits under its master's roof until the storm passes`() {
    val shed = Vec3L(8, 0, 0)
    ai.spawnChest(shed, structureId = 1, masterId = MASTER_ID)
    ai.roofedSpots += shed
    val id = bestia()
    ai.storm = true

    ai.tickUntilGoal(id, SHELTER)
    assertWalksTo(id, shed)
    ai.tick(times = 20 * 10)
    assertEquals(SHELTER, ai.goalNameOf(id), "it left the roof while the storm went on")

    ai.storm = false
    ai.tickUntil(describe = { "it never stopped sheltering" }) { ai.goalNameOf(id) != SHELTER }
  }

  @Test
  fun `a roof of another master is no shelter, a town door is`() {
    val strangersShed = Vec3L(4, 0, 0)
    ai.spawnChest(strangersShed, structureId = 1, masterId = 2L)
    ai.roofedSpots += strangersShed
    val door = Vec3L(0, 8, 0)
    ai.doorsteps += door
    val id = bestia()
    ai.storm = true

    ai.tickUntilGoal(id, SHELTER)
    assertWalksTo(id, door)
  }

  @Test
  fun `with no roof near it waits the storm out at home`() {
    val id = bestia()
    val field = Vec3L(9, 0, 0)
    ai.teleport(id, field)
    ai.storm = true

    ai.tickUntilGoal(id, SHELTER)
    assertWalksTo(id, home)
  }

  @Test
  fun `a bestia under its home roof waits there`() {
    ai.roofedSpots += home
    val id = bestia()
    ai.storm = true

    ai.tickUntilGoal(id, SHELTER)
    assertWalksTo(id, home)
    ai.tick(times = 20 * 10)
    assertTrue(ai.positionOf(id).distance(home) <= 1, "it walked off from under its roof")
  }

  @Test
  fun `a crafter under a roof works on through a storm, and one in the open puts its station down`() {
    val roofedBench = Vec3L(6, 0, 0)
    val crafter = bestia(job = BestiaJob.CRAFT)
    ai.structures.add(workbench(1L, roofedBench))
    ai.tickUntil {
      ai.world.get(crafter, WorkAssignment::class) != null &&
        ai.positionOf(crafter).distance(roofedBench) <= StationWorkers.WORK_RADIUS
    }
    // A hut over the bench and all the ground a crafter strays over while it works there.
    ai.roofedSpots += hutOver(roofedBench, StationWorkers.WORK_RADIUS + 1)

    ai.storm = true
    repeat(20 * 10) {
      ai.tick()
      assertNotEquals(null, ai.world.get(crafter, WorkAssignment::class), "it left a roofed station in the storm")
    }

    ai.roofedSpots.clear()
    ai.tickUntil(describe = { "it worked on in the open" }) { ai.world.get(crafter, WorkAssignment::class) == null }
  }

  private fun hutOver(middle: Vec3L, radius: Long): List<Vec3L> {
    return (-radius..radius).flatMap { dx -> (-radius..radius).map { dy -> Vec3L(middle.x + dx, middle.y + dy, middle.z) } }
  }

  private fun workbench(id: Long, at: Vec3L): StructureEntry {
    return StructureEntry(
      id, StaticEntityKind.WORKBENCH, MASTER_ID, ownerAccountId = null, at, yaw = 0f,
      queue = listOf(QueueEntry(recipeId = 1L, amount = 2)), takesAnyCrafter = true,
    )
  }

  @Test
  fun `a bold bestia works on through a storm`() {
    val id = bestia(Courage.BOLD)
    ai.storm = true

    assertNeverShelters(id, "a bold bestia hid from the storm")
  }

  @Test
  fun `a rule keeps a careful bestia out in the storm`() {
    val id = bestia(rules = listOf(OrderRule(OrderRule.Condition.STORM, null, OrderRule.Action.KEEP_WORKING)))
    ai.storm = true

    assertNeverShelters(id, "the keep-working rule was ignored")
  }

  @Test
  fun `a rule sends a bold bestia under a roof`() {
    val id = bestia(Courage.BOLD, listOf(OrderRule(OrderRule.Condition.STORM, null, OrderRule.Action.SHELTER)))
    ai.teleport(id, Vec3L(9, 0, 0))
    ai.storm = true

    ai.tickUntilGoal(id, SHELTER)
  }

  @Test
  fun `a wild mob weathers the storm`() {
    val wild = ai.spawnMob("passive_wanderer", home)
    ai.storm = true

    assertNeverShelters(wild, "a wild mob looked for a roof")
  }

  private companion object {
    const val SHELTER = "Shelter"
    const val MASTER_ID = 7L
  }
}
