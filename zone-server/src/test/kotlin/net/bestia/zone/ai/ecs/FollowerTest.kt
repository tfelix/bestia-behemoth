package net.bestia.zone.ai.ecs

import net.bestia.zone.ai.core.state.CommonKeys
import net.bestia.zone.ai.domain.bestia.BestiaDomain
import net.bestia.zone.ai.domain.bestia.NamedPlace
import net.bestia.zone.ai.profile.AiConfig
import net.bestia.zone.ai.profile.BestiaJob
import net.bestia.zone.bestia.diary.BestiaHappened
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.prop.StructureEntry
import net.bestia.zone.prop.station.QueueEntry
import net.bestia.zone.prop.station.WorkAssignment
import net.bestia.zone.util.EntityId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/** A bestia that follows its master while they play, and goes to its named area, or stays put, once they leave. */
class FollowerTest {

  private lateinit var ai: AiPipelineFixture

  private val home = Vec3L(0, 0, 0)

  @BeforeEach
  fun setup() {
    ai = AiPipelineFixture()
  }

  private fun follower(fallback: BestiaJob? = null, areaPlaceId: Long? = null): EntityId {
    val orders = AiConfig(BestiaJob.FOLLOW, fallbackJob = fallback, areaPlaceId = areaPlaceId)
    val id = ai.spawnMob("passive_wanderer", home, orders = orders)
    ai.world.add(id, OwnedBestia(masterId = MASTER, playerBestiaId = id))
    return id
  }

  private fun masterPlaysAt(at: Vec3L): EntityId {
    val master = ai.spawnPlayer(at)
    ai.sessions.activateSession(ACCOUNT, MASTER, master)
    return master
  }

  private fun masterLeaves() {
    ai.sessions.removeSession(ACCOUNT)
  }

  private fun workbench(structureId: Long, at: Vec3L) {
    ai.structures.add(
      StructureEntry(
        structureId, StaticEntityKind.WORKBENCH, MASTER, ownerAccountId = null, at, yaw = 0f,
        queue = listOf(QueueEntry(recipeId = 1L, amount = 2)), takesAnyCrafter = true,
      )
    )
  }

  private fun workplaceOf(id: EntityId): Long? = ai.world.get(id, WorkAssignment::class)?.structureId

  private fun assertCatchesUp(id: EntityId, master: Vec3L) {
    ai.tickUntil(describe = { "it never caught up with $master, stood at ${ai.positionOf(id)}" }) {
      ai.positionOf(id).distance(master) <= BestiaDomain.FOLLOW_LEASH
    }
  }

  @Test
  fun `it catches up with its master wherever they walk`() {
    val id = follower()
    val master = masterPlaysAt(home)

    val field = Vec3L(20, 0, 0)
    ai.teleport(master, field)
    ai.tickUntilGoal(id, STAY_NEAR_MASTER)
    assertCatchesUp(id, field)

    val ford = Vec3L(20, 18, 0)
    ai.teleport(master, ford)
    assertCatchesUp(id, ford)
  }

  @Test
  fun `it follows the bestia its master drives`() {
    val id = follower()
    masterPlaysAt(home)
    val driven = follower()
    ai.world.add(driven, PlayerControlled)
    ai.sessions.registerPlayerBestiaEntity(ACCOUNT, MASTER, playerBestiaId = driven, playerBestiaEntityId = driven)
    ai.sessions.activateEntity(ACCOUNT, driven)

    val meadow = Vec3L(-16, 0, 0)
    ai.teleport(driven, meadow)

    assertCatchesUp(id, meadow)
  }

  @Test
  fun `it stays awake and by its master, however tired`() {
    val id = follower()
    masterPlaysAt(home)
    ai.setDrive(id, CommonKeys.TIREDNESS, 100)
    // What it planned before it first looked for its master is dropped at its next think.
    ai.tickUntil { ai.beliefOf(id, BestiaDomain.MASTER_AT_PLAY) == true }
    ai.tick(times = 20)

    repeat(20 * 10) {
      ai.tick()
      assertNotEquals(SLEEP, ai.goalNameOf(id), "it fell asleep while its master played")
    }
  }

  @Test
  fun `its fallback job waits while its master plays`() {
    workbench(1L, Vec3L(4, 0, 0))
    val id = follower(fallback = BestiaJob.CRAFT)
    masterPlaysAt(home)

    ai.tick(times = 20 * 10)

    assertNull(workplaceOf(id), "it went to work beside its master")
  }

  @Test
  fun `once its master leaves it walks to its named area and works its fallback job there`() {
    val area = Vec3L(30, 0, 0)
    ai.places[AREA] = NamedPlace(AREA, MASTER, "Workshop", NamedPlace.Kind.AREA, area, 8, null)
    workbench(1L, Vec3L(32, 0, 0))
    val id = follower(fallback = BestiaJob.CRAFT, areaPlaceId = AREA)
    masterPlaysAt(home)
    ai.tickUntil { ai.beliefOf(id, BestiaDomain.MASTER_AT_PLAY) == true }

    masterLeaves()

    ai.tickUntil(describe = { "it works at ${workplaceOf(id)}, stands at ${ai.positionOf(id)}" }) { workplaceOf(id) == 1L }
    assertEquals(emptyList<BestiaHappened>(), ai.told.filter { it.kind == BestiaHappened.Kind.FOLLOW_NO_HOME })
  }

  @Test
  fun `with no named area it stays where its master left it, works there, and says so once`() {
    val id = follower(fallback = BestiaJob.CRAFT)
    val master = masterPlaysAt(home)
    val camp = Vec3L(60, 0, 0)
    ai.teleport(master, camp)
    assertCatchesUp(id, camp)
    workbench(1L, Vec3L(64, 0, 0))

    masterLeaves()

    ai.tickUntil(describe = { "it works at ${workplaceOf(id)}, stands at ${ai.positionOf(id)}" }) { workplaceOf(id) == 1L }
    ai.tick(times = 20 * 5)
    assertEquals(1, ai.told.count { it.kind == BestiaHappened.Kind.FOLLOW_NO_HOME })
  }

  private companion object {
    const val MASTER = 1L
    const val ACCOUNT = 9L
    const val AREA = 3L
    const val STAY_NEAR_MASTER = "StayNearMaster"
    const val SLEEP = "Sleep"
  }
}
