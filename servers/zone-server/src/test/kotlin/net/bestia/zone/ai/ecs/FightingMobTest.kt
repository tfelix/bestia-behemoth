package net.bestia.zone.ai.ecs

import io.mockk.every
import io.mockk.verify
import net.bestia.zone.ai.domain.bestia.SkillAttack
import net.bestia.zone.battle.attack.AttackOutcome
import net.bestia.zone.battle.ecs.status.Taunted
import net.bestia.zone.bestia.DefaultAttack
import net.bestia.zone.casting.AiSkillCaster
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.skill.SkillArchetype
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

  /** The tick each skill was last used on: every skill here recovers for [COOLDOWN]. */
  private val usedOn = mutableMapOf<Long, Long>()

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
      usedOn[thirdArg()] = ai.world.tickCount
      AiSkillCaster.Result.LANDED
    }
    every { ai.skills.isWorthCasting(any(), any(), any(), any()) } answers {
      val last = usedOn[thirdArg()]
      last == null || ai.world.tickCount - last >= COOLDOWN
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
  fun `it uses the hardest-hitting skill that is ready`() {
    ai.spawnPlayer(Vec3L(1, 0, 0))
    listOf(10f, 30f, 20f, 40f).forEachIndexed { i, strength ->
      every { ai.skills.strengthOf(any(), any(), SKILLS[i].skillId, any()) } returns strength
    }
    ai.spawnMob("aggressive_melee", Vec3L(0, 0, 0), skillAttacks = SKILLS)

    ai.tick(times = SIXTY_SECONDS)

    assertEquals(listOf(4L, 2L, 3L, 1L), attacks.filterNotNull().take(4))
  }

  @Test
  fun `it heals only below half its health`() {
    ai.spawnPlayer(Vec3L(1, 0, 0))
    every { ai.skills.archetypeOf(HEAL.skillId) } returns SkillArchetype.HEAL
    val mob = ai.spawnMob("aggressive_melee", Vec3L(0, 0, 0), health = 50, maxHealth = 100, skillAttacks = SKILLS)

    ai.tick(times = SIXTY_SECONDS)
    assertFalse(HEAL.skillId in attacks)

    ai.setHealth(mob, 49)
    ai.tickUntil(maxTicks = 2 * TWO_SECONDS, describe = { "it never healed" }) { HEAL.skillId in attacks }
  }

  @Test
  fun `it heals and strengthens itself though its target is further away than those skills reach`() {
    ai.spawnPlayer(Vec3L(6, 0, 0))
    val heal = SkillAttack("heal", range = 5, skillId = 1L)
    val buff = SkillAttack("buff", range = 5, skillId = 2L)
    every { ai.skills.archetypeOf(heal.skillId) } returns SkillArchetype.HEAL
    every { ai.skills.archetypeOf(buff.skillId) } returns SkillArchetype.BUFF
    ai.spawnMob(
      "aggressive_melee", Vec3L(0, 0, 0), health = 10, maxHealth = 100,
      defaultAttack = DefaultAttack.RANGED, skillAttacks = listOf(heal, buff)
    )

    ai.tick(times = SIXTY_SECONDS)

    assertEquals(setOf(heal.skillId, buff.skillId), attacks.filterNotNull().toSet())
  }

  @Test
  fun `a hurt mob heals first, then strengthens itself, then weakens its target, then hits`() {
    ai.spawnPlayer(Vec3L(1, 0, 0))
    val archetypes = listOf(SkillArchetype.ULTIMATE, SkillArchetype.DEBUFF, SkillArchetype.BUFF, SkillArchetype.HEAL)
    archetypes.forEachIndexed { i, archetype -> every { ai.skills.archetypeOf(SKILLS[i].skillId) } returns archetype }
    every { ai.skills.strengthOf(any(), any(), SKILLS.first().skillId, any()) } returns 1000f
    ai.spawnMob("aggressive_melee", Vec3L(0, 0, 0), health = 10, maxHealth = 100, skillAttacks = SKILLS)

    ai.tick(times = SIXTY_SECONDS)

    assertEquals(listOf(4L, 3L, 2L, 1L), attacks.filterNotNull().take(4))
  }

  @Test
  fun `it does not even try a skill that would change nothing`() {
    ai.spawnPlayer(Vec3L(1, 0, 0))
    val buff = SKILLS.first()
    every { ai.skills.archetypeOf(buff.skillId) } returns SkillArchetype.BUFF
    every { ai.skills.isWorthCasting(any(), any(), buff.skillId, any()) } returns false
    ai.spawnMob("aggressive_melee", Vec3L(0, 0, 0), skillAttacks = SKILLS)

    ai.tick(times = SIXTY_SECONDS)
    verify(exactly = 0) { ai.skills.cast(any(), any(), buff.skillId, any()) }

    every { ai.skills.isWorthCasting(any(), any(), buff.skillId, any()) } returns true
    ai.tickUntil(maxTicks = 2 * TWO_SECONDS, describe = { "it never renewed its buff" }) { buff.skillId in attacks }
  }

  @Test
  fun `a skill that is refused every time holds up no other and is not tried on every tick`() {
    ai.spawnPlayer(Vec3L(1, 0, 0))
    val refused = SKILLS.first()
    every { ai.skills.archetypeOf(refused.skillId) } returns SkillArchetype.DEBUFF
    every { ai.skills.cast(any(), any(), refused.skillId, any()) } returns AiSkillCaster.Result.REFUSED
    ai.spawnMob("aggressive_melee", Vec3L(0, 0, 0), skillAttacks = SKILLS)

    ai.tick(times = SIXTY_SECONDS)

    SKILLS.drop(1).forEach { skill -> assertTrue(attacks.count { it == skill.skillId } >= 5, "${skill.id} in $attacks") }
    verify(atMost = 60) { ai.skills.cast(any(), any(), refused.skillId, any()) }
  }

  @Test
  fun `it tries one skill per tick`() {
    ai.spawnPlayer(Vec3L(1, 0, 0))
    val triedOn = mutableListOf<Long>()
    every { ai.skills.cast(any(), any(), any(), any()) } answers {
      triedOn += ai.world.tickCount
      AiSkillCaster.Result.REFUSED
    }
    ai.spawnMob("aggressive_melee", Vec3L(0, 0, 0), skillAttacks = SKILLS)

    ai.tick(times = SIXTY_SECONDS)

    assertTrue(triedOn.isNotEmpty())
    assertEquals(triedOn.distinct(), triedOn)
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

    const val COOLDOWN = 20 * 10

    val SKILLS = (1L..4L).map { SkillAttack("skill-$it", range = 6, skillId = it) }
    val HEAL = SKILLS.first()
  }
}
