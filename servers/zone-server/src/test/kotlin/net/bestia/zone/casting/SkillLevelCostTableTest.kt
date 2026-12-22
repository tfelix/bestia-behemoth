package net.bestia.zone.casting

import io.mockk.every
import io.mockk.mockk
import net.bestia.zone.battle.LineOfSightService
import net.bestia.zone.casting.scripts.Heal
import net.bestia.zone.casting.scripts.master.Firebolt
import net.bestia.zone.skill.SkillArea
import net.bestia.zone.skill.persistence.Skill
import net.bestia.zone.skill.persistence.SkillMechanics
import net.bestia.zone.skill.persistence.SkillRepository
import net.bestia.zone.skill.SkillTargetType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SkillLevelCostTableTest {

  private val los = LineOfSightService()

  private val fireBolt = skill(FIRE_BOLT, "FIRE_BOLT", "Firebolt", manaCost = 18).apply { castTime = 2.0f }
  private val heal = skill(HEAL, "HEAL", "Heal", manaCost = 13)
  private val unscripted = skill(PASSIVE, "PASSIVE", script = null, manaCost = 0)
  private val shockwave = areaSkill(SHOCKWAVE, "SHOCKWAVE", SkillMechanics(selfCentred = true))
  private val flat = skill(FLAT, "FLAT", "Flat", manaCost = 5)

  private val sut = SkillLevelCostTable(
    mockk<SkillRepository> { every { findAll() } returns listOf(fireBolt, heal, unscripted, flat, shockwave) },
    SkillStrategyFactory(listOf(Firebolt(los), Heal(los), Flat())),
  ).apply { warmUp() }

  @Test
  fun `a script that prices its levels gets the cost it charges at each of them`() {
    assertEquals(listOf(18, 16, 14, 12, 10), sut.of(FIRE_BOLT, 5).map { Math.round(it.castTimeSeconds * 10) })
    assertEquals(listOf(13, 16, 19), sut.of(HEAL, 3).map { it.manaCost })
  }

  @Test
  fun `a skill that costs the catalogue's single values at every level gets no table`() {
    assertTrue(sut.of(FLAT, 5).isEmpty())
    assertTrue(sut.of(PASSIVE, 5).isEmpty())
    assertTrue(sut.of(UNKNOWN, 5).isEmpty())
  }

  @Test
  fun `a skill not learned yet still gets its first level`() {
    assertEquals(listOf(18), sut.of(FIRE_BOLT, 0).map { Math.round(it.castTimeSeconds * 10) })
  }

  @Test
  fun `a skill around its caster gets a table, since the client's Attack DB does not say where it lands`() {
    assertEquals(listOf(SkillArea(tiles = 2, aroundCaster = true)), sut.of(SHOCKWAVE, 1).map { it.area })
  }

  private class Flat : SkillStrategy {
    override fun isCastPossible(ctx: SkillContext): Boolean = true
    override fun execute(ctx: SkillContext) = null
  }

  private fun areaSkill(id: Long, identifier: String, mechanics: SkillMechanics) = Skill(
    id = id,
    identifier = identifier,
    strength = null,
    script = "Flat",
    manaCost = 5,
    range = 9,
    targetType = SkillTargetType.AOE_GROUND,
    needsLineOfSight = false,
    requiredLevel = 0,
    aoeRadius = 2.0,
    mechanics = mechanics,
  )

  private fun skill(id: Long, identifier: String, script: String?, manaCost: Int) = Skill(
    id = id,
    identifier = identifier,
    strength = null,
    script = script,
    manaCost = manaCost,
    range = 9,
    targetType = SkillTargetType.ENEMY,
    needsLineOfSight = false,
    requiredLevel = 0,
  )

  private companion object {
    const val FIRE_BOLT = 1L
    const val HEAL = 2L
    const val PASSIVE = 3L
    const val FLAT = 4L
    const val UNKNOWN = 5L
    const val SHOCKWAVE = 6L
  }
}
