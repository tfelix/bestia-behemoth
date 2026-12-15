package net.bestia.zone.ai.ecs

import net.bestia.zone.ai.domain.bestia.BestiaDomain
import net.bestia.zone.geometry.Vec3L
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/** An aggressive mob sees 8 tiles; in thick fog it keeps 40 % of that, so 3 tiles. */
class WeatherSightScenarioTest {

  private lateinit var ai: AiPipelineFixture

  @BeforeEach
  fun setup() {
    ai = AiPipelineFixture()
  }

  @Test
  fun `in thick fog a mob does not notice a player it would see on a clear day`() {
    ai.weatherSightShare = THICK_FOG
    val mob = ai.spawnMob("aggressive_melee", Vec3L(0, 0, 0))
    ai.spawnPlayer(Vec3L(6, 0, 0))

    ai.tick(times = TWO_SECONDS)

    assertNotEquals(true, ai.agentOf(mob).memory.get(BestiaDomain.ENEMY_IN_SIGHT))
  }

  @Test
  fun `in thick fog a mob still notices a player right next to it`() {
    ai.weatherSightShare = THICK_FOG
    val mob = ai.spawnMob("aggressive_melee", Vec3L(0, 0, 0))
    val player = ai.spawnPlayer(Vec3L(3, 0, 0))

    ai.tickUntilGoal(mob, "KillEnemy")

    assertEquals(player, ai.agentOf(mob).memory.get(BestiaDomain.TARGET_ID))
  }

  @Test
  fun `when the fog lifts the mob notices the player`() {
    ai.weatherSightShare = THICK_FOG
    val mob = ai.spawnMob("aggressive_melee", Vec3L(0, 0, 0))
    val player = ai.spawnPlayer(Vec3L(6, 0, 0))
    ai.tick(times = TWO_SECONDS)

    ai.weatherSightShare = 1.0
    ai.tickUntilGoal(mob, "KillEnemy")

    assertEquals(player, ai.agentOf(mob).memory.get(BestiaDomain.TARGET_ID))
  }

  private companion object {
    const val THICK_FOG = 0.4
    const val TWO_SECONDS = 20 * 2
  }
}
