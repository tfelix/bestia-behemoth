package net.bestia.zone.ai.domain.bestia.action

import net.bestia.zone.ai.bt.Locomotion
import net.bestia.zone.ai.bt.leaves.MoveTo
import net.bestia.zone.ai.bt.leaves.StandStill
import net.bestia.zone.ai.core.action.Action
import net.bestia.zone.ai.core.behavior.BtContext
import net.bestia.zone.ai.core.behavior.BtNode
import net.bestia.zone.ai.core.behavior.Status
import net.bestia.zone.ai.core.action.ActionTemplate
import net.bestia.zone.ai.core.effect.Effects
import net.bestia.zone.ai.core.precondition.Precondition
import net.bestia.zone.ai.core.state.WorldState
import net.bestia.zone.ai.domain.bestia.BestiaDomain
import net.bestia.zone.geometry.Vec3L

/**
 * Grounds [BestiaDomain.Goals.SHELTER]: walks to its shelter spot, then waits there. Waiting never finishes, so the
 * storm passing is what ends it, as with a villager in a doorway. A bestia pushed off its spot plans the walk again.
 */
class ShelterActionTemplate(private val locomotion: Locomotion) : ActionTemplate {
  override val id = "shelter"

  override fun ground(state: WorldState): List<Action> {
    val spot = state.get(BestiaDomain.SHELTER_SPOT)
    val wait = Action(
      name = "waitOutStorm",
      preconditions = listOf(Precondition(BestiaDomain::atShelter)),
      effects = listOf(Effects.set(BestiaDomain.WAITED_OUT_STORM, true)),
      cost = { 1f },
      behavior = { WaitOutStorm(spot, locomotion) },
    )
    spot ?: return listOf(wait)
    state.get(BestiaDomain.POSITION) ?: return listOf(wait)

    val walk = Action(
      name = "walkToShelter",
      preconditions = listOf(Precondition(BestiaDomain::seeksShelter)),
      effects = listOf(Effects.set(BestiaDomain.POSITION, spot)),
      // Cheaper than returnHome, which ends anywhere inside the wander radius and so short of the roof.
      cost = { s -> BestiaDomain.distanceOrMax(s.get(BestiaDomain.POSITION), spot) * 0.5f },
      behavior = { MoveTo(spot, locomotion, arrivalRadius = BestiaDomain.SHELTER_ARRIVAL_RADIUS) },
    )

    return listOf(walk, wait)
  }

  /** Planned from what perception last saw, so it checks the live spot and gives up once it is no longer there. */
  private class WaitOutStorm(private val spot: Vec3L?, private val locomotion: Locomotion) : BtNode {

    override fun tick(context: BtContext): Status {
      val atSpot = spot != null &&
        locomotion.distanceTo(context.world, context.entityId, spot) <= BestiaDomain.SHELTER_ARRIVAL_RADIUS
      if (!atSpot && context.memory.get(BestiaDomain.UNDER_ROOF) != true) return Status.FAILURE

      return StandStill.tick(context)
    }

    override fun toString(): String = "WaitOutStorm(at $spot)"
  }
}
