package net.bestia.zone.ai.ecs

import io.mockk.every
import io.mockk.verify
import net.bestia.zone.ai.domain.bestia.SkillAttack
import net.bestia.zone.battle.ecs.skill.Channel
import net.bestia.zone.battle.attack.AttackOutcome
import net.bestia.zone.battle.ecs.skill.Casting
import net.bestia.zone.battle.ecs.status.Taunted
import net.bestia.zone.casting.AiSkillCaster
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.util.EntityId
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** A mob whose area attack has a cast bar: it does nothing else until the bar is gone. */
class CastingMobTest {

  private lateinit var ai: AiPipelineFixture
  private lateinit var mobCasting: Casting
  private var swings = 0
  private val struck = mutableListOf<EntityId>()

  @BeforeEach
  fun setup() {
    ai = AiPipelineFixture()
    mobCasting = Casting(SKILL, 1, targetEntityId = null, targetPosition = Vec3L(1, 0, 0), totalSeconds = 2f)
    every { ai.attackExecution.attack(any(), any(), any(), any()) } answers {
      swings++
      struck += thirdArg<EntityId>()
      AttackOutcome.SWUNG
    }
    every { ai.skills.cast(any(), any(), any(), any()) } returns AiSkillCaster.Result.REFUSED
  }

  @Test
  fun `a casting mob neither walks after its target nor swings at it`() {
    val player = ai.spawnPlayer(Vec3L(1, 0, 0))
    val mob = castingMob(at = Vec3L(0, 0, 0))
    ai.tick(times = 20)
    val castFrom = positionOf(mob)
    val swingsBefore = swings

    ai.teleport(player, Vec3L(7, 0, 0))
    ai.tick(times = 40)

    assertEquals(castFrom, positionOf(mob))
    assertEquals(swingsBefore, swings)
    verify(exactly = 1) { ai.skills.cast(any(), mob, SKILL, player) }
  }

  @Test
  fun `a mob holding a channel stands still until it runs out`() {
    val player = ai.spawnPlayer(Vec3L(1, 0, 0))
    val mob = castingMob(at = Vec3L(0, 0, 0))
    val castFrom = positionOf(mob)
    ai.world.remove(mob, Casting::class)
    ai.world.add(mob, Channel(SKILL, 1, null, Vec3L(1, 0, 0), intervalSeconds = 1f, totalSeconds = 60f))
    val swingsBefore = swings

    ai.teleport(player, Vec3L(4, 0, 0))
    ai.tick(times = 40)

    assertEquals(castFrom, positionOf(mob))
    assertEquals(swingsBefore, swings)
  }

  @Test
  fun `the first hit it takes does not make it plan its way out of the cast`() {
    val player = ai.spawnPlayer(Vec3L(1, 0, 0))
    val mob = castingMob(at = Vec3L(0, 0, 0))

    ai.recordHit(victim = mob, attacker = player)
    ai.tick(times = 40)
    assertEquals("KillEnemy", ai.goalNameOf(mob))

    ai.world.remove(mob, Casting::class)
    ai.tickUntilGoal(mob, "KillAttacker")
  }

  @Test
  fun `a taunt does not make it plan its way out of the cast, but it strikes the taunter afterwards`() {
    val player = ai.spawnPlayer(Vec3L(1, 0, 0))
    val taunter = ai.spawnPlayer(Vec3L(-1, 0, 0))
    val mob = castingMob(at = Vec3L(0, 0, 0))
    val plan = ai.agentOf(mob).currentPlan

    ai.world.add(mob, Taunted(taunter))
    ai.tick(times = 40)
    assertSame(plan, ai.agentOf(mob).currentPlan)

    ai.world.remove(mob, Casting::class)
    ai.tickUntil(describe = { "it never struck the taunter" }) { taunter in struck }
    assertFalse(player in struck)
  }

  @Test
  fun `once the cast is gone it fights on with its default attack`() {
    val player = ai.spawnPlayer(Vec3L(1, 0, 0))
    val mob = castingMob(at = Vec3L(0, 0, 0))
    val swingsBefore = swings

    ai.world.remove(mob, Casting::class)
    ai.tick(times = 20)

    assertNotEquals(swingsBefore, swings)
  }

  @Test
  fun `a mob that used its skill from afar closes in and bites until it can use it again`() {
    val player = ai.spawnPlayer(Vec3L(5, 0, 0))
    every { ai.skills.cast(any(), any(), SKILL, player) } returns
      AiSkillCaster.Result.LANDED andThen AiSkillCaster.Result.REFUSED
    val mob = ai.spawnMob("aggressive_melee", Vec3L(0, 0, 0), skillAttacks = listOf(BURST))
    bitesWithinReachOf(mob, player)

    ai.tickUntil(describe = { "it never bit (d=${ai.distanceBetween(mob, player)})" }) { swings > 0 }
    verify(atLeast = 2) { ai.skills.cast(any(), mob, SKILL, player) }
  }

  @Test
  fun `a biting mob goes after a target that walks off`() {
    val player = ai.spawnPlayer(Vec3L(1, 0, 0))
    val mob = ai.spawnMob("aggressive_melee", Vec3L(0, 0, 0))
    bitesWithinReachOf(mob, player)
    ai.tickUntil(describe = { "it never bit" }) { swings > 0 }

    ai.teleport(player, Vec3L(6, 0, 0))

    ai.tickUntil(maxTicks = 20 * 5, describe = { "it stood still (d=${ai.distanceBetween(mob, player)})" }) {
      ai.distanceBetween(mob, player) <= 1
    }
  }

  private fun bitesWithinReachOf(mob: EntityId, player: EntityId) {
    every { ai.attackExecution.attack(any(), mob, player, any()) } answers {
      if (ai.distanceBetween(mob, player) > 1) {
        AttackOutcome.OUT_OF_RANGE
      } else {
        swings++
        AttackOutcome.SWUNG
      }
    }
  }

  /** A mob that has just begun its cast. */
  private fun castingMob(at: Vec3L): EntityId {
    val mob = ai.spawnMob("aggressive_melee", at, skillAttacks = listOf(BURST))
    every { ai.skills.cast(any(), mob, SKILL, any()) } answers {
      ai.world.add(mob, mobCasting)
      AiSkillCaster.Result.CASTING
    } andThen AiSkillCaster.Result.REFUSED

    ai.tickUntil(describe = { "the mob never cast (goal ${ai.goalNameOf(mob)})" }) { ai.world.has(mob, Casting::class) }
    assertTrue(ai.world.has(mob, Casting::class))

    return mob
  }

  private fun positionOf(id: EntityId): Vec3L {
    return ai.world.getOrThrow(id, Position::class).toVec3L()
  }

  private companion object {
    const val SKILL = 2035L
    val BURST = SkillAttack("burst", range = 6, skillId = SKILL)
  }
}
