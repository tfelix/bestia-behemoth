package net.bestia.zone.ai.domain.bestia.action

import net.bestia.zone.ai.bt.ActionLeaf
import net.bestia.zone.ai.bt.Locomotion
import net.bestia.zone.ai.bt.leaves.Pursue
import net.bestia.zone.ai.core.behavior.BtContext
import net.bestia.zone.ai.core.behavior.BtNode
import net.bestia.zone.ai.bt.selector
import net.bestia.zone.ai.core.action.Action
import net.bestia.zone.ai.core.action.ActionTemplate
import net.bestia.zone.ai.core.behavior.Status
import net.bestia.zone.ai.core.effect.Effects
import net.bestia.zone.ai.core.state.WorldState
import net.bestia.zone.ai.bt.leaves.BasicAttack
import net.bestia.zone.ai.bt.leaves.ShootHeldWeapon
import net.bestia.zone.ai.bt.leaves.UseSkill
import net.bestia.zone.ai.domain.bestia.AttackDefinition
import net.bestia.zone.ai.domain.bestia.BestiaDomain
import net.bestia.zone.ai.domain.bestia.DefaultAttackDefinition
import net.bestia.zone.ai.domain.bestia.HeldWeaponShot
import net.bestia.zone.ai.domain.bestia.SkillAttack
import net.bestia.zone.battle.attack.AttackExecutionService
import net.bestia.zone.battle.attack.BasicAttackResolver
import net.bestia.zone.battle.status.AttackSpeed
import net.bestia.zone.casting.AiSkillCaster
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.util.EntityId

/**
 * Grounds the whole fight as one action as soon as any of its [attacks] reaches the target. Which attack comes next
 * is decided in the fight, blow by blow, so the planner never has to choose between them.
 */
class AttackActionTemplate(
  private val attacks: List<AttackDefinition>,
  private val skills: AiSkillCaster,
  private val attackExecution: AttackExecutionService,
  private val basicAttacks: BasicAttackResolver,
  private val locomotion: Locomotion,
) : ActionTemplate {
  override val id = "attack"

  override fun ground(state: WorldState): List<Action> {
    val position = state.get(BestiaDomain.POSITION) ?: return emptyList()
    val targetPosition = state.get(BestiaDomain.TARGET_POSITION) ?: return emptyList()
    val targetId = state.get(BestiaDomain.TARGET_ID) ?: return emptyList()
    val distance = position.distance(targetPosition)

    val available = attacksAvailable(state)
    val inRange = available.filter { distance <= it.range }
    if (inRange.isEmpty()) return emptyList()

    val skillAttacks = available.filterIsInstance<SkillAttack>()
    val strike = closestStrike(inRange) ?: furthestStrike(available)

    return listOf(
      Action(
        name = "attack(${strike?.id ?: "skills"})",
        effects = listOf(Effects.set(BestiaDomain.TARGET_DEAD, true)),
        behavior = { fightUntilDead(targetId, skillAttacks, strike) },
      )
    )
  }

  /**
   * Keeps striking until the target is actually dead, and only *then* reports SUCCESS.
   *
   * The distinction matters because the action's effect claims `TARGET_DEAD`, and effects are written
   * back on success — so an action that succeeded after a single swing would leave the bestia believing
   * it had killed something that is still hitting it. Succeeding only on a real death keeps the belief
   * honest, and the whole fight is one plan step rather than a replan per swing.
   *
   * The selector reads in priority order: if the target is gone we are done; a skill that can be used is used; else
   * strike, and go after a target out of reach. The cadence is the strike's own attack delay, not a `cooldown { }`
   * around it, so it survives a replan instead of resetting with the tree.
   *
   * Between two skills the bestia fights with [strike], which may have a shorter reach than they do.
   */
  private fun fightUntilDead(targetId: Long, skillAttacks: List<SkillAttack>, strike: AttackDefinition?): BtNode {
    val reach = strike?.range ?: skillAttacks.minOf { it.range }

    return selector {
      condition("target is dead") { ctx -> !ctx.world.isAlive(targetId) }
      if (skillAttacks.isNotEmpty()) {
        sequence {
          node(SkillRotation(targetId, skillAttacks, skills, locomotion))
          run("still fighting") { Status.RUNNING }
        }
      }
      sequence {
        strike?.let { node(strikeOnce(targetId, it)) }
        optional { node(Pursue(targetId, reach, locomotion)) }
        run("still fighting") { Status.RUNNING }
      }
    }
  }

  /** Always succeeds: a strike that waits for its delay or misses its reach must not keep the bestia from following. */
  private fun strikeOnce(targetId: Long, attack: AttackDefinition): BtNode {
    val strike = when (attack) {
      is DefaultAttackDefinition -> BasicAttack(targetId, attackExecution, attack.attack)
      is HeldWeaponShot -> ShootHeldWeapon(targetId, attackExecution, basicAttacks, attack.baseAttackMotionMs)
      is SkillAttack -> error("A skill is used by UseSkill, not struck: ${attack.id}")
    }

    return ActionLeaf("strike with ${attack.id}") { ctx ->
      strike.tick(ctx)
      Status.SUCCESS
    }
  }

  /** While the held weapon can shoot, the shot stands in for the species' own default attacks. */
  private fun attacksAvailable(state: WorldState): List<AttackDefinition> {
    val reach = state.get(BestiaDomain.SHOT_REACH) ?: return attacks
    val defaults = attacks.filterIsInstance<DefaultAttackDefinition>()
    val motionMs = defaults.firstOrNull()?.attack?.baseAttackMotionMs ?: AttackSpeed.BARE_HANDED_MOTION_MS

    return attacks - defaults.toSet() + HeldWeaponShot(reach, motionMs)
  }

  /**
   * The strike with the shortest reach that still reaches. A species that bites and shoots bites whoever stands next
   * to it.
   */
  private fun closestStrike(inRange: List<AttackDefinition>): AttackDefinition? {
    return inRange.filter { it !is SkillAttack }.minByOrNull { it.range }
  }

  /** The strike a bestia still out of reach gets to use first as it closes in. */
  private fun furthestStrike(attacks: List<AttackDefinition>): AttackDefinition? {
    return attacks.filter { it !is SkillAttack }.maxByOrNull { it.range }
  }

  /**
   * Uses the skills in reach in turn, with a pause between two of them. SUCCESS once one has landed, RUNNING while
   * one is cast, FAILURE otherwise, so the bestia strikes instead. Tries one skill per tick, as a refused cast is
   * not free.
   */
  private class SkillRotation(
    private val targetId: EntityId,
    skillAttacks: List<SkillAttack>,
    private val caster: AiSkillCaster,
    private val locomotion: Locomotion,
  ) : BtNode {

    private val leastRecentFirst = ArrayDeque(skillAttacks)

    /** A lone skill is paced by its own cooldown. */
    private val pausesBetweenSkills = skillAttacks.size > 1
    private var hasJustUsedOne = false
    private var nextUseTick = 0L

    override fun tick(context: BtContext): Status {
      // Counted from the first tick it is free to act again, so a cast bar does not eat up the pause.
      if (hasJustUsedOne) {
        hasJustUsedOne = false
        nextUseTick = context.currentTick + context.ticksFor(SECONDS_BETWEEN_SKILLS)
      }
      if (context.currentTick < nextUseTick) return Status.FAILURE

      val target = context.world.get(targetId, Position::class)?.toVec3L() ?: return Status.FAILURE
      val distance = locomotion.distanceTo(context.world, context.entityId, target)
      val skill = leastRecentFirst.firstOrNull { distance <= it.range } ?: return Status.FAILURE
      leastRecentFirst.remove(skill)
      leastRecentFirst.addLast(skill)

      val status = UseSkill(targetId, skill.skillId, caster).tick(context)
      hasJustUsedOne = pausesBetweenSkills && status != Status.FAILURE
      return status
    }

    override fun toString(): String = "SkillRotation(target=$targetId, skills=${leastRecentFirst.map { it.id }})"
  }

  private companion object {
    /** Keeps a boss from opening with all its skills at once. */
    const val SECONDS_BETWEEN_SKILLS = 2f
  }
}
