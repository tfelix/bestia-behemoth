package net.bestia.zone.casting.scripts.bestia

import net.bestia.zone.battle.LineOfSightService
import net.bestia.zone.battle.ecs.effects.ActiveStatusEffect
import net.bestia.zone.battle.ecs.effects.StatusEffects
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.battle.status.StatusEffectPolarity
import net.bestia.zone.casting.SkillStrategy
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.skill.SkillArchetype
import net.bestia.zone.skill.SkillTargetType
import net.bestia.zone.skill.persistence.OnHitStatus
import net.bestia.zone.skill.persistence.Skill
import net.bestia.zone.skill.persistence.SkillMechanics
import net.bestia.zone.util.EntityId
import org.junit.jupiter.api.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** When a skill that leaves a status is worth a creature's turn: only while the status is not up already. */
class UsefulSkillsTest {

  private val losService = LineOfSightService()
  private val world = testWorld()
  private val mob = world.createEntity { }
  private val player = world.createEntity { }

  @Test
  fun `a buff is useful until its caster has it`() {
    val endow = skill(SkillArchetype.BUFF, status = StatusEffectId.ENDOWED)
    give(player, StatusEffectId.ENDOWED)
    assertTrue(BestiaBuffSkill().isUsefulAt(endow), "only the player has it")

    give(mob, StatusEffectId.ENDOWED)

    assertFalse(BestiaBuffSkill().isUsefulAt(endow))
  }

  @Test
  fun `a buff whose row names no status empowers`() {
    give(mob, StatusEffectId.EMPOWERED)

    assertFalse(BestiaBuffSkill().isUsefulAt(skill(SkillArchetype.BUFF)))
  }

  @Test
  fun `a debuff is useful until its target has all it leaves`() {
    val curse = skill(SkillArchetype.DEBUFF, onHit = listOf(StatusEffectId.CONFUSED, StatusEffectId.BLIND))
    give(mob, StatusEffectId.CONFUSED, StatusEffectId.BLIND)
    give(player, StatusEffectId.CONFUSED)
    assertTrue(BestiaDebuffSkill(losService).isUsefulAt(curse), "the player still sees")

    give(player, StatusEffectId.CONFUSED, StatusEffectId.BLIND)

    assertFalse(BestiaDebuffSkill(losService).isUsefulAt(curse))
  }

  @Test
  fun `a debuff whose row names no status weakens`() {
    give(player, StatusEffectId.WEAKENED)

    assertFalse(BestiaDebuffSkill(losService).isUsefulAt(skill(SkillArchetype.DEBUFF)))
  }

  @Test
  fun `a stone curse is no use on a target that is stone already`() {
    give(player, StatusEffectId.STONE)

    assertFalse(BestiaDebuffSkill(losService).isUsefulAt(skill(SkillArchetype.DEBUFF, onHit = listOf(StatusEffectId.STONING))))
  }

  @Test
  fun `a ward is useful until its caster stands in one, a mire until its target does`() {
    val ward = skill(SkillArchetype.BUFF, mechanics = SkillMechanics(zoneStatus = StatusEffectId.SHELTERED.name))
    val mire = skill(SkillArchetype.DEBUFF, mechanics = SkillMechanics(zoneStatus = StatusEffectId.QUAGMIRED.name))
    assertTrue(BestiaZoneSkill(losService).isUsefulAt(ward))
    assertTrue(BestiaZoneSkill(losService).isUsefulAt(mire))

    give(mob, StatusEffectId.SHELTERED)
    give(player, StatusEffectId.QUAGMIRED)

    assertFalse(BestiaZoneSkill(losService).isUsefulAt(ward))
    assertFalse(BestiaZoneSkill(losService).isUsefulAt(mire))
  }

  @Test
  fun `a dispel is only useful against a target with a buff`() {
    assertFalse(Dispel(losService).isUsefulAt(skill(SkillArchetype.DEBUFF)))
    give(player, StatusEffectId.WEAKENED, polarity = StatusEffectPolarity.DEBUFF)
    assertFalse(Dispel(losService).isUsefulAt(skill(SkillArchetype.DEBUFF)))

    give(player, StatusEffectId.EMPOWERED, polarity = StatusEffectPolarity.BUFF)

    assertTrue(Dispel(losService).isUsefulAt(skill(SkillArchetype.DEBUFF)))
  }

  @Test
  fun `a target already stripped or controlled is left alone`() {
    assertTrue(StripArmor(losService).isUsefulAt(skill(SkillArchetype.DEBUFF)))
    assertTrue(ControlUndead(losService).isUsefulAt(skill(SkillArchetype.DEBUFF)))

    give(player, StatusEffectId.ARMOR_STRIPPED, StatusEffectId.CONTROLLED)

    assertFalse(StripArmor(losService).isUsefulAt(skill(SkillArchetype.DEBUFF)))
    assertFalse(ControlUndead(losService).isUsefulAt(skill(SkillArchetype.DEBUFF)))
  }

  private fun SkillStrategy.isUsefulAt(skill: Skill): Boolean {
    return isUseful(world, skill, casterId = mob, targetId = player)
  }

  private fun give(
    id: EntityId,
    vararg statuses: StatusEffectId,
    polarity: StatusEffectPolarity = StatusEffectPolarity.NEUTRAL,
  ) {
    world.add(id, StatusEffects(statuses.map { ActiveStatusEffect(it.id, 1, 10f, polarity = polarity) }.toMutableList()))
  }

  private fun skill(
    archetype: SkillArchetype,
    status: StatusEffectId? = null,
    onHit: List<StatusEffectId> = emptyList(),
    mechanics: SkillMechanics = SkillMechanics(onHit = onHit.map { OnHitStatus(it.name) }),
  ): Skill {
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
      archetype = archetype,
      statusEffect = status?.name,
      mechanics = mechanics,
    )
  }
}
