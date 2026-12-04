package net.bestia.zone.townsfolk.domain.action

import net.bestia.zone.ai.bt.leaves.BasicAttack
import net.bestia.zone.ai.bt.selector
import net.bestia.zone.ai.core.action.Action
import net.bestia.zone.ai.core.action.ActionTemplate
import net.bestia.zone.ai.core.effect.Effects
import net.bestia.zone.ai.core.behavior.BtContext
import net.bestia.zone.ai.core.behavior.Status
import net.bestia.zone.ai.core.precondition.Precondition
import net.bestia.zone.ai.core.state.WorldState
import net.bestia.zone.battle.attack.AttackExecutionService
import net.bestia.zone.battle.attack.BattleAttack
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.townsfolk.domain.TownsfolkDomain

/**
 * Strikes the thief, or the thief's bestia, with the plain swing every entity has.
 *
 * Never reports success, as [ShelterAtDoorActionTemplate] never does: the chase ends when the thief leaves town or
 * the warrant runs out, which takes the goal away. It fails instead, and so asks for a new plan, when the target
 * fell, stepped out of reach, or the sense picked another one, such as the next bestia.
 */
class StrikeThiefActionTemplate(private val attacks: AttackExecutionService) : ActionTemplate {
  override val id = "strikeThief"

  override fun ground(state: WorldState): List<Action> {
    val target = state.get(TownsfolkDomain.THIEF_ID) ?: return emptyList()

    return listOf(
      Action(
        name = "strikeThief",
        preconditions = listOf(Precondition { inReach(it) }),
        effects = listOf(Effects.set(TownsfolkDomain.THIEF_STOPPED, true)),
        cost = { 1f },
        behavior = { strikeWhileInReach(target) },
      )
    )
  }

  private fun strikeWhileInReach(target: Long) = selector {
    sequence {
      condition("still the target, alive and in reach") { ctx -> isStillOn(ctx, target) }
      optional { node(BasicAttack(target, attacks, BattleAttack.getBasicMeleeAttack())) }
      run("still fighting") { Status.RUNNING }
    }
  }

  private fun isStillOn(context: BtContext, target: Long): Boolean {
    val world = context.world
    val self = world.get(context.entityId, Position::class)?.toVec3L() ?: return false
    val targetAt = world.get(target, Position::class)?.toVec3L() ?: return false

    return world.isAlive(target) && context.memory.get(TownsfolkDomain.THIEF_ID) == target &&
      self.distance(targetAt) <= BattleAttack.MELEE_REACH
  }

  private fun inReach(state: WorldState): Boolean {
    val thiefAt = state.get(TownsfolkDomain.THIEF_POSITION) ?: return false
    val position = state.get(TownsfolkDomain.POSITION) ?: return false

    return position.distance(thiefAt) <= BattleAttack.MELEE_REACH
  }
}
