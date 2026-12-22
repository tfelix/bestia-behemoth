package net.bestia.zone.ai.ecs

import net.bestia.zone.ai.core.state.Blackboard
import net.bestia.zone.ai.core.state.CommonKeys
import net.bestia.zone.geometry.Vec3L
import org.junit.jupiter.api.Test
import kotlin.math.abs
import kotlin.test.assertTrue

/** That the `wanderer` profile keeps up with a home that moves along the road, through the real pipeline. */
class WandererFollowScenarioTest {

  private val ai = AiPipelineFixture()

  @Test
  fun `the body keeps up with its company on the road`() {
    val start = Vec3L(100, 100, 0)
    val body = ai.spawnMob("wanderer", start)
    var furthest = 0L

    // As WandererBodies does it: home moves on twice a second, here at the professor's 2.5 tiles a second.
    repeat(HALF_SECONDS) { step ->
      val home = Vec3L(start.x + (step * 1.25).toLong(), start.y, 0)
      ai.agentOf(body).memory.set(CommonKeys.HOME_POSITION, home, Blackboard.PERMANENT)
      ai.tick(times = 10)
      furthest = maxOf(furthest, abs(home.x - ai.positionOf(body).x))
    }

    assertTrue(furthest <= 25, "it fell $furthest tiles behind")
  }

  private companion object {
    const val HALF_SECONDS = 240
  }
}
