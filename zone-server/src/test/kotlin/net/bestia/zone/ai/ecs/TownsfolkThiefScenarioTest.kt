package net.bestia.zone.ai.ecs

import io.mockk.verify
import net.bestia.zone.ai.core.state.HourWindow
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.townsfolk.domain.Occupation
import net.bestia.zone.townsfolk.ecs.TownsfolkIdentity
import net.bestia.zone.townsfolk.ecs.Wanted
import net.bestia.zone.util.EntityId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * A theft from the temple box, through the real pipeline: the guard who saw it goes for the thief's bestia while
 * the thief is in town, and goes back to his post once the thief is gone.
 */
class TownsfolkThiefScenarioTest {

  private lateinit var ai: AiPipelineFixture

  private val post = Vec3L(100, 100, 0)

  @BeforeEach
  fun setup() {
    ai = AiPipelineFixture()
    ai.hourOfDay = WORKING_HOUR
  }

  @Test
  fun `the guard who saw the theft strikes the thief's bestia`() {
    val guard = ai.spawnTownsfolk(GUARD, home = post, post = post, identity = GUARD_IDENTITY)
    ai.tickUntilGoal(guard, "WorkShift")
    val thief = wantedThief(Vec3L(post.x + 8, post.y, post.z), seenBy = GUARD_IDENTITY)
    val bestia = ai.spawnOwnedBestia(Vec3L(post.x + 6, post.y, post.z), masterId = THIEF_MASTER)

    ai.tickUntilGoal(guard, "ApprehendThief")
    ai.tickUntil(20 * 30, describe = { "the guard never swung at the bestia" }) {
      runCatching { verify { ai.attackExecution.attack(ai.world, guard, bestia, any()) } }.isSuccess
    }

    verify(exactly = 0) { ai.attackExecution.attack(ai.world, guard, thief, any()) }
  }

  @Test
  fun `a guard who did not see it stays at his post`() {
    val guard = ai.spawnTownsfolk(GUARD, home = post, post = post, identity = GUARD_IDENTITY)
    ai.tickUntilGoal(guard, "WorkShift")
    wantedThief(Vec3L(post.x + 8, post.y, post.z), seenBy = OTHER_WITNESS)
    ai.spawnOwnedBestia(Vec3L(post.x + 6, post.y, post.z), masterId = THIEF_MASTER)

    ai.tick(times = 20 * 5)

    assertEquals("WorkShift", ai.goalNameOf(guard))
  }

  @Test
  fun `once the thief is out of town the guard lets them go`() {
    val guard = ai.spawnTownsfolk(GUARD, home = post, post = post, identity = GUARD_IDENTITY)
    ai.tickUntilGoal(guard, "WorkShift")
    wantedThief(Vec3L(post.x + 8, post.y, post.z), seenBy = GUARD_IDENTITY)
    ai.spawnOwnedBestia(Vec3L(post.x + 6, post.y, post.z), masterId = THIEF_MASTER)
    ai.tickUntilGoal(guard, "ApprehendThief")

    ai.townAt = { null }

    ai.tickUntilGoal(guard, "WorkShift")
  }

  private fun wantedThief(at: Vec3L, seenBy: Long): EntityId {
    val thief = ai.spawnPlayer(at)
    ai.world.add(thief, Wanted(settlement = 1, untilMs = System.currentTimeMillis() + 60_000, seenBy = setOf(seenBy)))

    return thief
  }

  private companion object {
    const val WORKING_HOUR = 9

    /** `spawnPlayer` makes master 1. */
    const val THIEF_MASTER = 1L

    val GUARD_IDENTITY = TownsfolkIdentity.of(settlement = 1, household = 0, member = 0)
    val OTHER_WITNESS = TownsfolkIdentity.of(settlement = 1, household = 1, member = 0)

    val GUARD = Occupation("guard", "guard", "barracks", HourWindow(6, 18), HourWindow(22, 6), true)
  }
}
