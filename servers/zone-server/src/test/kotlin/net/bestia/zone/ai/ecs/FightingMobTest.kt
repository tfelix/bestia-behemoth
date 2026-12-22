package net.bestia.zone.ai.ecs

import io.mockk.every
import io.mockk.verify
import net.bestia.zone.ai.domain.bestia.SkillAttack
import net.bestia.zone.battle.attack.AttackOutcome
import net.bestia.zone.battle.ecs.status.Taunted
import net.bestia.zone.bestia.DefaultAttack
import net.bestia.zone.casting.AiSkillCaster
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.util.EntityId
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** What a mob does once it is in a fight: which attacks it uses, and whom it strikes. */
class FightingMobTest {

  private lateinit var ai: AiPipelineFixture

  /** Everything the mob did, in order: the skill it used, or null for a swing. */
  private val attacks = mutableListOf<Long?>()
  private val struck = mutableListOf<EntityId>()

  @BeforeEach
  fun setup() {
    ai = AiPipelineFixture()
    every { ai.attackExecution.attack(any(), any(), any(), any()) } answers {
      attacks += null
      struck += thirdArg<EntityId>()
      AttackOutcome.SWUNG
    }
    every { ai.skills.cast(any(), any(), any(), any()) } answers {
      attacks += thirdArg<Long>()
      AiSkillCaster.Result.LANDED
    }
  }

  @Test
  fun `a mob uses every skill it has in one fight`() {
    ai.spawnPlayer(Vec3L(1, 0, 0))
    ai.spawnMob("aggressive_melee", Vec3L(0, 0, 0), skillAttacks = SKILLS)

    ai.tick(times = SIXTY_SECONDS)

    assertEquals(SKILLS.map { it.skillId }.toSet(), attacks.filterNotNull().toSet())
  }

  @Test
  fun `it strikes with its default attack between two skills`() {
    ai.spawnPlayer(Vec3L(1, 0, 0))
    ai.spawnMob("aggressive_melee", Vec3L(0, 0, 0), skillAttacks = SKILLS)

    ai.tick(times = SIXTY_SECONDS)

    val backToBack = attacks.zipWithNext().filter { (first, second) -> first != null && second != null }
    assertEquals(emptyList(), backToBack)
  }

  @Test
  fun `it uses the skills that are ready while the others recover`() {
    ai.spawnPlayer(Vec3L(1, 0, 0))
    every { ai.skills.cast(any(), any(), SKILLS.first().skillId, any()) } returns AiSkillCaster.Result.REFUSED
    ai.spawnMob("aggressive_melee", Vec3L(0, 0, 0), skillAttacks = SKILLS)

    ai.tick(times = SIXTY_SECONDS)

    assertEquals(SKILLS.drop(1).map { it.skillId }.toSet(), attacks.filterNotNull().toSet())
  }

  @Test
  fun `it does not try a skill its target is too far away for`() {
    ai.spawnPlayer(Vec3L(5, 0, 0))
    val near = SkillAttack("near", range = 2, skillId = 1L)
    val far = SkillAttack("far", range = 6, skillId = 2L)
    ai.spawnMob("aggressive_melee", Vec3L(0, 0, 0), defaultAttack = DefaultAttack.RANGED, skillAttacks = listOf(near, far))

    ai.tick(times = SIXTY_SECONDS)

    verify(exactly = 0) { ai.skills.cast(any(), any(), near.skillId, any()) }
    assertTrue(far.skillId in attacks)
  }

  @Test
  fun `a taunted mob leaves whoever it was striking and strikes only the taunter`() {
    val first = ai.spawnPlayer(Vec3L(1, 0, 0))
    val taunter = ai.spawnPlayer(Vec3L(-1, 0, 0))
    val mob = ai.spawnMob("aggressive_melee", Vec3L(0, 0, 0))
    ai.recordHit(victim = mob, attacker = first)
    ai.tickUntil(describe = { "it never struck its attacker" }) { first in struck }
    ai.tickUntilGoal(mob, "KillAttacker")

    ai.world.add(mob, Taunted(taunter))
    ai.tick(times = TWO_SECONDS)
    struck.clear()
    ai.tick(times = SIXTY_SECONDS)

    assertTrue(struck.isNotEmpty())
    assertEquals(setOf(taunter), struck.toSet())
  }

  @Test
  fun `a mob between two equally near players keeps its plan`() {
    val one = ai.spawnPlayer(Vec3L(1, 0, 0))
    val other = ai.spawnPlayer(Vec3L(-2, 0, 0))
    val mob = fightingMob()
    val plan = ai.agentOf(mob).currentPlan

    repeat(10) {
      ai.teleport(one, Vec3L(2, 0, 0))
      ai.teleport(other, Vec3L(-1, 0, 0))
      ai.tick(times = TWO_SECONDS / 2)
      ai.teleport(one, Vec3L(1, 0, 0))
      ai.teleport(other, Vec3L(-2, 0, 0))
      ai.tick(times = TWO_SECONDS / 2)
    }

    assertSame(plan, ai.agentOf(mob).currentPlan)
    assertEquals(setOf(one), struck.toSet())
  }

  @Test
  fun `a mob two players hit in turn keeps its plan`() {
    val one = ai.spawnPlayer(Vec3L(1, 0, 0))
    val other = ai.spawnPlayer(Vec3L(-1, 0, 0))
    val mob = ai.spawnMob("aggressive_melee", Vec3L(0, 0, 0))
    ai.recordHit(victim = mob, attacker = one)
    ai.tickUntilGoal(mob, "KillAttacker")
    val plan = ai.agentOf(mob).currentPlan

    repeat(10) {
      ai.recordHit(victim = mob, attacker = other)
      Thread.sleep(2)
      ai.tick(times = TWO_SECONDS / 2)
      ai.recordHit(victim = mob, attacker = one)
      Thread.sleep(2)
      ai.tick(times = TWO_SECONDS / 2)
    }

    assertSame(plan, ai.agentOf(mob).currentPlan)
    assertFalse(other in struck)
  }

  @Test
  fun `a mob turns on a player who comes clearly nearer than the one it is after`() {
    val archer = ai.spawnPlayer(Vec3L(7, 0, 0))
    every { ai.attackExecution.attack(any(), any(), archer, any()) } returns AttackOutcome.OUT_OF_RANGE
    val mob = ai.spawnMob("aggressive_melee", Vec3L(0, 0, 0), defaultAttack = DefaultAttack.RANGED)
    ai.tickUntilGoal(mob, "KillEnemy")

    val swordsman = ai.spawnPlayer(Vec3L(1, 0, 0))

    ai.tickUntil(describe = { "it never turned on the swordsman" }) { swordsman in struck }
  }

  private fun fightingMob(): EntityId {
    val mob = ai.spawnMob("aggressive_melee", Vec3L(0, 0, 0))
    ai.tickUntil(describe = { "it never struck" }) { struck.isNotEmpty() }

    return mob
  }

  private companion object {
    const val TWO_SECONDS = 40
    const val SIXTY_SECONDS = 20 * 60

    val SKILLS = (1L..4L).map { SkillAttack("skill-$it", range = 6, skillId = it) }
  }
}
