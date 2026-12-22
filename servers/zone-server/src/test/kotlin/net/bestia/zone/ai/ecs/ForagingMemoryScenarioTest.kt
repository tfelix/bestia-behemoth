package net.bestia.zone.ai.ecs

import net.bestia.zone.ai.domain.bestia.BestiaDomain
import net.bestia.zone.ai.perception.ForageSense
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.util.EntityId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/** What creatures remember about food must never stop one from grazing on good ground. */
class ForagingMemoryScenarioTest {

  private lateinit var ai: AiPipelineFixture

  @BeforeEach
  fun setup() {
    ai = AiPipelineFixture()
    ai.grazeableGround = true
  }

  @Test
  fun `a creature that knows plenty of food does not stop one far away from grazing`() {
    leadOverManySpots(ai.spawnMob("passive_wanderer", Vec3L(0, 0, 0)))

    hungerAndGraze(ai.spawnMob("passive_wanderer", FAR_AWAY))
  }

  @Test
  fun `a creature taken far from the food it knows grazes where it is`() {
    val mob = ai.spawnMob("passive_wanderer", Vec3L(0, 0, 0))
    leadOverManySpots(mob)

    leadTo(mob, FAR_AWAY)

    hungerAndGraze(mob)
  }

  @Test
  fun `a creature grazes again after its first meal`() {
    val mob = ai.spawnMob("passive_wanderer", Vec3L(0, 0, 0))

    repeat(3) { hungerAndGraze(mob) }
  }

  @Test
  fun `a creature remembers only a few spots however far it roams`() {
    val mob = ai.spawnMob("passive_wanderer", Vec3L(0, 0, 0))

    leadOverManySpots(mob)

    assertEquals(ForageSense.MAX_REMEMBERED, ai.beliefOf(mob, BestiaDomain.KNOWN_VEGETATION)?.size)
  }

  @Test
  fun `one that never grazes remembers no food`() {
    val townsperson = ai.spawnMob("townsfolk_commoner", Vec3L(0, 0, 0))

    ai.tick(times = SENSE_TICKS)

    assertNull(ai.beliefOf(townsperson, BestiaDomain.KNOWN_VEGETATION))
  }

  private fun leadOverManySpots(mob: EntityId) {
    repeat(50) { step -> leadTo(mob, Vec3L(step * 10L, 0, 0)) }
  }

  /** Puts [mob] down at [to] and lets it notice the place before it gets hungry. */
  private fun leadTo(mob: EntityId, to: Vec3L) {
    ai.teleport(mob, to)
    ai.setDrive(mob, BestiaDomain.HUNGER, 0)
    ai.tick(times = SENSE_TICKS)
  }

  private fun hungerAndGraze(mob: EntityId) {
    ai.setDrive(mob, BestiaDomain.HUNGER, 95)

    ai.tickUntil(describe = { "it never grazed (goal=${ai.goalNameOf(mob)}, hunger=${ai.beliefOf(mob, BestiaDomain.HUNGER)})" }) {
      (ai.beliefOf(mob, BestiaDomain.HUNGER) ?: 100) <= 15
    }
  }

  private companion object {
    /** Three seconds, so the forage sense runs at least once. */
    const val SENSE_TICKS = 60

    val FAR_AWAY = Vec3L(0, 1_000, 0)
  }
}
