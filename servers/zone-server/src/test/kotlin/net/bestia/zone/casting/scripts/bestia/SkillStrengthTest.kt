package net.bestia.zone.casting.scripts.bestia

import net.bestia.zone.battle.BattleContextFixture
import net.bestia.zone.battle.LineOfSightService
import net.bestia.zone.battle.attack.AttackStrategyFactory
import net.bestia.zone.battle.attack.AttackType
import net.bestia.zone.casting.RecordingSkillWorld
import net.bestia.zone.casting.SkillContext
import net.bestia.zone.casting.SkillContextFixture
import net.bestia.zone.skill.SkillTargetType
import net.bestia.zone.skill.persistence.Skill
import net.bestia.zone.skill.persistence.SkillMechanics
import org.junit.jupiter.api.Test
import java.util.Random
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** What a creature takes one use of a skill to be worth, by which it picks the hardest-hitting one. */
class SkillStrengthTest {

  private val losService = LineOfSightService()
  private val physical = BestiaPhysicalSkill(AttackStrategyFactory(losService, Random(1)), Random(1))
  private val bolt = BestiaMagicSkill(losService)
  private val area = BestiaAreaSkill(losService)
  private val dot = BestiaDotSkill(losService)

  @Test
  fun `a power strike beats a strike, and several blows beat one`() {
    val strike = physical.strengthOf(ctx(power = 1.3f))

    assertTrue(physical.strengthOf(ctx(power = 2f)) > strike)
    assertEquals(strike * 2.5f, physical.strengthOf(ctx(power = 1.3f, SkillMechanics(hitsMin = 2, hitsMax = 3))), 0.01f)
  }

  @Test
  fun `a shot is weighed by the ranged attack, a strike by the melee one`() {
    val melee = physical.strengthOf(ctx(attackType = AttackType.MELEE_PHYSICAL))
    val shot = physical.strengthOf(ctx(attackType = AttackType.RANGED_PHYSICAL))

    assertTrue(melee > shot, "this fighter is strong but clumsy: $melee against $shot")
  }

  @Test
  fun `what a skill is weighed at is what it deals before defence`() {
    val dealt = bolt.execute(ctx())!!.amount.toFloat()

    assertEquals(dealt + SOFT_MAGIC_DEFENSE, bolt.strengthOf(ctx()), 1f)
  }

  @Test
  fun `a storm that lasts beats a burst of the same power, but not by every second it lasts`() {
    val burst = area.strengthOf(ctx(power = 0.5f))
    val storm = area.strengthOf(ctx(power = 0.5f, SkillMechanics(areaSeconds = 6f)))
    val channelled = area.strengthOf(ctx(power = 0.5f, SkillMechanics(channelSeconds = 4f, channelInterval = 1f)))

    assertTrue(storm > burst && storm < burst * 6)
    assertTrue(channelled > burst && channelled < burst * 5)
  }

  @Test
  fun `pillars that fall anywhere in the area count for nothing beyond the first burst`() {
    val pillars = SkillMechanics(channelSeconds = 4f, channelInterval = 0.5f, pillars = true)

    assertEquals(area.strengthOf(ctx()), area.strengthOf(ctx(mechanics = pillars)))
  }

  @Test
  fun `a patch is worth more than one of its ticks`() {
    val world = RecordingSkillWorld()
    dot.execute(ctx(world = world))
    val patch = world.spawnedAreaEffects.single().effect

    val worth = dot.strengthOf(ctx())

    assertTrue(worth > patch.damagePerTick && worth < patch.damagePerTick * patch.remainingTicks)
  }

  @Test
  fun `a skill that deals no damage is worth nothing`() {
    assertEquals(0f, BestiaHealSkill().strengthOf(ctx()))
    assertEquals(0f, BestiaDebuffSkill(losService).strengthOf(ctx()))
  }

  private fun ctx(
    power: Float = 1f,
    mechanics: SkillMechanics = SkillMechanics.NONE,
    attackType: AttackType = AttackType.MELEE_PHYSICAL,
    world: RecordingSkillWorld = RecordingSkillWorld(),
  ): SkillContext {
    val attack = BattleContextFixture.attack(level = 3, aoeRadius = 2.0).copy(power = power, attackType = attackType)
    val attacker = BattleContextFixture.battleEntity(level = 30, intelligence = 30, strength = 40, dexterity = 10)
    val defender = BattleContextFixture.battleEntity(id = BattleContextFixture.DEFENDER_ID, magicDefense = SOFT_MAGIC_DEFENSE)

    return SkillContextFixture.skillCtx(
      BattleContextFixture.entityCtx(attack, attacker, defender), world, skill = skill(mechanics)
    )
  }

  private fun skill(mechanics: SkillMechanics): Skill {
    return Skill(
      id = 1L,
      identifier = "test_skill",
      strength = null,
      script = null,
      manaCost = 0,
      range = 6,
      targetType = SkillTargetType.ENEMY,
      needsLineOfSight = false,
      requiredLevel = 0,
      mechanics = mechanics,
    )
  }

  private companion object {
    const val SOFT_MAGIC_DEFENSE = 5
  }
}
