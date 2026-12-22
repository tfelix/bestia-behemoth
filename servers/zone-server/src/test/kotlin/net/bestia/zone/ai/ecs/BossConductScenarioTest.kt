package net.bestia.zone.ai.ecs

import net.bestia.zone.ai.core.state.Blackboard
import net.bestia.zone.ai.domain.bestia.BestiaDomain
import net.bestia.zone.battle.Element
import net.bestia.zone.battle.Size
import net.bestia.zone.battle.ecs.status.Nature
import net.bestia.zone.entity.ecs.EntityVisual
import net.bestia.zone.entity.ecs.VisualKind
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.util.EntityId
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** What the agenda of a world boss asks of its body, through the real AI pipeline. */
class BossConductScenarioTest {

  private val ai = AiPipelineFixture()
  private val home = Vec3L(0, 0, 0)
  private val boss = wild("aggressive_melee", home, isBoss = true)

  private fun wild(profile: String, at: Vec3L, isBoss: Boolean): EntityId {
    val id = ai.spawnMob(profile, at)
    ai.aoi.setEntityPosition(id, at)
    ai.world.add(id, EntityVisual(VisualKind.BESTIA, 3))
    ai.world.add(id, Nature(Element.NORMAL, Size.BIG, boss = isBoss))
    return id
  }

  private fun memory(): Blackboard {
    return ai.agentOf(boss).memory
  }

  @Test
  fun `it hunts down wild bestias when it is time to, and other bosses never`() {
    val prey = wild("passive_wanderer", Vec3L(30, 0, 0), isBoss = false)
    wild("passive_wanderer", Vec3L(10, 0, 0), isBoss = true)

    repeat(40) { ai.tick() }
    assertNotEquals("KillEnemy", ai.goalNameOf(boss), "it leaves them alone at any other time")

    memory().set(BestiaDomain.HUNTS_PREY, true)
    ai.tickUntilGoal(boss, "KillEnemy")

    assertEquals(prey, ai.beliefOf(boss, BestiaDomain.TARGET_ID))
  }

  @Test
  fun `a player comes before any prey`() {
    wild("passive_wanderer", Vec3L(3, 0, 0), isBoss = false)
    val player = ai.spawnPlayer(Vec3L(6, 0, 0))
    memory().set(BestiaDomain.HUNTS_PREY, true)

    ai.tickUntilGoal(boss, "KillEnemy")

    assertEquals(player, ai.beliefOf(boss, BestiaDomain.TARGET_ID))
  }

  @Test
  fun `breaking off, it walks home past whoever attacks it`() {
    ai.teleport(boss, Vec3L(120, 0, 0))
    val player = ai.spawnPlayer(Vec3L(118, 0, 0))
    memory().set(BestiaDomain.BREAKING_OFF, true)

    repeat(20 * 5) {
      if (it % 20 == 0) ai.recordHit(boss, player)
      ai.tick()
    }

    assertEquals("ReturnHome", ai.goalNameOf(boss))
    assertTrue(ai.positionOf(boss).x < 115, "it is at ${ai.positionOf(boss)}")
  }
}
