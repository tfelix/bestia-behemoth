package net.bestia.zone.ai.domain.bestia.action

import net.bestia.zone.ai.bt.ActionLeaf
import net.bestia.zone.ai.bt.Locomotion
import net.bestia.zone.ai.bt.leaves.Pursue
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
import net.bestia.zone.ai.domain.bestia.AttackEffectiveness
import net.bestia.zone.ai.domain.bestia.BestiaDomain
import net.bestia.zone.ai.domain.bestia.DefaultAttackDefinition
import net.bestia.zone.ai.domain.bestia.EffectivenessKey
import net.bestia.zone.ai.domain.bestia.HeldWeaponShot
import net.bestia.zone.ai.domain.bestia.SkillAttack
import net.bestia.zone.battle.attack.AttackExecutionService
import net.bestia.zone.battle.attack.BasicAttackResolver
import net.bestia.zone.battle.status.AttackSpeed
import net.bestia.zone.casting.AiSkillCaster

/**
 * Grounds one attack action per known [attacks] entry currently in range. All of them lead to the same
 * [BestiaDomain.TARGET_DEAD] outcome, so which one the planner picks comes down purely to
 * [Action.cost] — and that cost is scaled by [BestiaDomain.ATTACK_EFFECTIVENESS] (cheaper the more
 * effective it's remembered to be, a neutral [AttackEffectiveness.UNKNOWN_ESTIMATE] for anything never
 * tried against this archetype). This is what "pick the most suitable attack, try attacks out, remember
 * what works well" reduces to: no separate decision mechanism needed, A* already picks the cheapest path.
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
    val archetype = state.get(BestiaDomain.TARGET_ARCHETYPE) ?: UNKNOWN_ARCHETYPE
    val distance = position.distance(targetPosition)
    val effectiveness = state.get(BestiaDomain.ATTACK_EFFECTIVENESS) ?: emptyMap()

    val available = attacksAvailable(state)
    val inRange = available.filter { distance <= it.range }
    val defaultAttack = closestDefaultAttack(inRange)
    val fallback = defaultAttack ?: furthestDefaultAttack(available)

    return inRange
      .filter { it !is DefaultAttackDefinition || it == defaultAttack }
      .map { attack ->
        val estimate = effectiveness[EffectivenessKey(archetype, attack.id)] ?: AttackEffectiveness.UNKNOWN_ESTIMATE
        Action(
          name = "attack(${attack.id})",
          effects = listOf(Effects.set(BestiaDomain.TARGET_DEAD, true)),
          cost = { attack.baseCost * (1.5f - estimate.toFloat()) },
          behavior = { fightUntilDead(targetId, attack, fallback) },
        )
      }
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
   * Between two uses of its skill the bestia fights with [fallback], which may have a shorter reach than the skill.
   */
  private fun fightUntilDead(targetId: Long, attack: AttackDefinition, fallback: DefaultAttackDefinition?): BtNode {
    val strike = if (attack is SkillAttack) fallback else attack

    return selector {
      condition("target is dead") { ctx -> !ctx.world.isAlive(targetId) }
      if (attack is SkillAttack) {
        sequence {
          node(UseSkill(targetId, attack.skillId, skills, locomotion))
          run("still fighting") { Status.RUNNING }
        }
      }
      sequence {
        strike?.let { node(strikeOnce(targetId, it)) }
        optional { node(Pursue(targetId, (strike ?: attack).range, locomotion)) }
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
   * The default attack with the shortest reach that still reaches. A species that bites and shoots bites
   * whoever stands next to it.
   */
  private fun closestDefaultAttack(inRange: List<AttackDefinition>) =
    inRange.filterIsInstance<DefaultAttackDefinition>().minByOrNull { it.range }

  /** The default attack a bestia still out of reach gets to use first as it closes in. */
  private fun furthestDefaultAttack(attacks: List<AttackDefinition>): DefaultAttackDefinition? {
    return attacks.filterIsInstance<DefaultAttackDefinition>().maxByOrNull { it.range }
  }

  companion object {
    private const val UNKNOWN_ARCHETYPE = "unknown"
  }
}
