package net.bestia.zone.casting

import net.bestia.zone.battle.Sides
import net.bestia.zone.movement.ecs.Speed
import net.bestia.zone.battle.ecs.effects.StatusEffects
import net.bestia.zone.battle.ecs.skill.Casting
import net.bestia.zone.battle.ecs.status.CombatStats
import net.bestia.zone.battle.ecs.status.Mana
import net.bestia.zone.battle.ecs.status.Stamina
import net.bestia.zone.casting.ecs.SkillCooldowns
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.ecs.Dead
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.skill.SkillArchetype
import net.bestia.zone.skill.SkillTargetType
import net.bestia.zone.skill.ecs.KnownSkills
import net.bestia.zone.skill.persistence.Skill
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Service

/**
 * Casts for a creature its AI plays. An area attack gets a cast bar and is aimed at the tile its target stands on
 * when the bar starts, so whoever sees the marked ground can step out of it. Every other skill lands at once.
 */
@Service
class AiSkillCaster(
  private val skills: SkillExecutionService,
  private val strategies: SkillStrategyFactory,
  private val cooldowns: SkillCooldownService,
) {

  enum class Result {
    /** Nothing happened, and the creature is free to do something else. */
    REFUSED,
    LANDED,

    /** The cast bar runs. The skill lands once it is full, unless something breaks it off. */
    CASTING,
  }

  fun cast(world: World, casterId: EntityId, skillId: Long, targetId: EntityId): Result {
    val skill = skills.skillOf(skillId) ?: return Result.REFUSED
    val level = world.get(casterId, KnownSkills::class)?.levelOf(skillId) ?: 0
    if (level <= 0) return Result.REFUSED

    if (isAreaAttack(skill)) return castAtGround(world, casterId, skill, level, targetId)

    // A healing circle laid at the enemy's feet would leave the creature itself out.
    val aim = if (skill.archetype?.helpsOwnSide == true) casterId else targetId
    if (!skills.canCast(world, casterId, skillId, level, aim, targetPosition = null)) return Result.REFUSED

    skills.execute(world, casterId, skillId, level, aim, targetPosition = null)
    return Result.LANDED
  }

  /** What kind of skill the catalogue says [skillId] is, or null for one it does not know or does not sort. */
  fun archetypeOf(skillId: Long): SkillArchetype? {
    return skills.skillOf(skillId)?.archetype
  }

  /**
   * Whether [skillId] has recovered and would change anything. Cheap enough for every tick, unlike [cast], which alone
   * tells whether the creature can pay for it and its target can be hit.
   */
  fun isWorthCasting(world: World, casterId: EntityId, skillId: Long, targetId: EntityId): Boolean {
    val skill = skills.skillOf(skillId) ?: return false
    if (!strategies.isCastable(skill)) return false
    if (!cooldowns.isReady(world, casterId, skillId)) return false
    if (isAreaAttack(skill) && !cooldowns.mayStartCast(world, casterId)) return false

    return strategies.getSkillStrategy(skill).isUseful(world, skill, casterId, targetId)
  }

  /** See [SkillStrategy.strengthOf]. Costs as much as a [cast], so ask once per fight. */
  fun strengthOf(world: World, casterId: EntityId, skillId: Long, targetId: EntityId): Float {
    val level = world.get(casterId, KnownSkills::class)?.levelOf(skillId) ?: 0
    if (level <= 0) return 0f

    return skills.strengthOf(world, casterId, skillId, level, targetId)
  }

  private fun castAtGround(world: World, casterId: EntityId, skill: Skill, level: Int, targetId: EntityId): Result {
    if (!cooldowns.mayStartCast(world, casterId)) return Result.REFUSED
    // The ground can always be aimed at, so whether its target still counts is asked here.
    if (world.has(targetId, Dead::class)) return Result.REFUSED
    if (world.get(targetId, StatusEffects::class)?.isConcealed() == true) return Result.REFUSED

    val from = world.get(casterId, Position::class)?.toVec3L() ?: return Result.REFUSED
    val target = world.get(targetId, Position::class)?.toVec3L() ?: return Result.REFUSED
    val isSelfCentred = skill.mechanics.selfCentred
    if (isSelfCentred && from.distance(target) > (skill.aoeRadius ?: 0.0)) return Result.REFUSED

    val aim = if (isSelfCentred) from else target
    if (!skills.canCast(world, casterId, skill.id, level, targetEntityId = null, aim)) return Result.REFUSED

    val cost = strategies.getSkillStrategy(skill).costOf(skill, level)
    if (cost.castTimeSeconds <= 0f) {
      skills.execute(world, casterId, skill.id, level, targetEntityId = null, aim)
      return Result.LANDED
    }

    val seconds = castSeconds(world, casterId, cost.castTimeSeconds)
    Casting.begin(
      world,
      casterId,
      Casting(
        skillId = skill.id,
        skillLevel = level,
        targetEntityId = null,
        targetPosition = aim,
        totalSeconds = seconds,
        area = cost.area?.copy(harmsPlayers = !Sides.isPlayerSide(world, casterId)),
      )
    )
    cooldowns.pauseCasts(world, casterId, seconds + PAUSE_AFTER_CAST_SECONDS)

    return Result.CASTING
  }

  /** WIL does not shorten it, as it does a player's cast: one skill always leaves the same time to step out. */
  private fun castSeconds(world: World, casterId: EntityId, baseSeconds: Float): Float {
    val reduction = world.get(casterId, CombatStats::class)?.values?.castTimeReduction ?: 0

    return CastTime.seconds(baseSeconds, willpower = 0, reductionPercent = reduction)
  }

  private fun isAreaAttack(skill: Skill): Boolean {
    return skill.targetType == SkillTargetType.AOE_GROUND && skill.archetype?.helpsOwnSide != true
  }

  companion object {
    /**
     * A creature fights on without a cast for this long after one. A hit breaks a cast off unless a boss casts it, so
     * without a pause one under attack would only ever start casts.
     */
    const val PAUSE_AFTER_CAST_SECONDS = 4f

    val READS: ComponentClassSet = setOf(
      Position::class, KnownSkills::class, StatusEffects::class, CombatStats::class, Mana::class, Stamina::class,
      Dead::class, Speed::class,
    ) + Sides.READS

    val WRITES: ComponentClassSet = Casting.WRITES + SkillCooldowns::class
  }
}
