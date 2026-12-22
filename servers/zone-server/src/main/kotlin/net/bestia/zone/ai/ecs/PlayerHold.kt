package net.bestia.zone.ai.ecs

import net.bestia.zone.ai.core.state.Blackboard
import net.bestia.zone.ai.core.state.CommonKeys
import net.bestia.zone.ai.domain.bestia.HomeGround
import net.bestia.zone.battle.UnrulyGuard
import net.bestia.zone.battle.ecs.effects.StatusEffects
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.World
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.travel.Journey
import net.bestia.zone.travel.JourneyOrder
import net.bestia.zone.util.EntityId

/**
 * When a creature's own AI keeps its hands off: a player drives it, or it is on a journey a player ordered.
 * The bestia keeps walking even when attacked; its orders decide nothing until it arrives. An unruly bestia is
 * driven by its own AI even while its master holds it, see [net.bestia.zone.battle.UnrulyGuard].
 */
object PlayerHold {

  val READS: ComponentClassSet = setOf(PlayerControlled::class, Journey::class, StatusEffects::class)

  fun isHeld(world: World, id: EntityId): Boolean {
    val driven = world.has(id, PlayerControlled::class) && !UnrulyGuard.isUnruly(world, id)
    return driven || world.get(id, Journey::class)?.order == JourneyOrder.PLAYER
  }

  /**
   * Home becomes where the player left it, so it does not walk back to where it used to live, and it works there.
   * One that still has a [workplace] goes back to it and keeps its areas.
   */
  fun settleHome(agent: AiAgent, position: Vec3L, workplace: Vec3L?) {
    if (workplace != null) {
      agent.memory.set(CommonKeys.HOME_POSITION, workplace, Blackboard.PERMANENT)
    } else {
      HomeGround.settle(agent.memory, position)
    }
  }
}
