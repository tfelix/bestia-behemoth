package net.bestia.zone.ai.domain.bestia.action

import net.bestia.zone.ai.bt.Locomotion
import net.bestia.zone.ai.bt.leaves.TravelTo
import net.bestia.zone.ai.core.action.Action
import net.bestia.zone.ai.core.action.ActionTemplate
import net.bestia.zone.ai.core.behavior.BtContext
import net.bestia.zone.ai.core.behavior.BtNode
import net.bestia.zone.ai.core.behavior.Status
import net.bestia.zone.ai.core.effect.Effects
import net.bestia.zone.ai.core.state.WorldState
import net.bestia.zone.ai.domain.bestia.BestiaDomain
import net.bestia.zone.travel.JourneyService

/** Catches up with its master, grounding [BestiaDomain.Goals.STAY_NEAR_MASTER]. */
class FollowMasterActionTemplate(
  private val locomotion: Locomotion,
  private val journeys: JourneyService?,
) : ActionTemplate {
  override val id = "followMaster"

  override fun ground(state: WorldState): List<Action> {
    val position = state.get(BestiaDomain.POSITION) ?: return emptyList()
    val master = state.get(BestiaDomain.MASTER_POSITION) ?: return emptyList()

    return listOf(
      Action(
        name = "followMaster",
        effects = listOf(Effects.set(BestiaDomain.POSITION, master)),
        cost = { position.distance(master).toFloat() },
        behavior = { CatchUp(locomotion, journeys) },
      )
    )
  }

  /**
   * Walks to where its master stands now, read from memory every tick: the master keeps moving, and a walk to where
   * they stood when the plan was made would end behind them. Far behind, it travels along the roads first.
   */
  private class CatchUp(private val locomotion: Locomotion, private val journeys: JourneyService?) : BtNode {
    private var travel: BtNode? = null

    override fun tick(context: BtContext): Status {
      val master = context.memory.get(BestiaDomain.MASTER_POSITION) ?: return Status.FAILURE
      val distance = locomotion.distanceTo(context.world, context.entityId, master)
      if (distance <= ARRIVAL_TILES) return Status.SUCCESS

      if (travel == null && journeys != null && distance > TRAVEL_TILES) travel = TravelTo(master, journeys)
      travel?.let { leg ->
        if (leg.tick(context) == Status.RUNNING) return Status.RUNNING
        // Arrived where the master was, or the roads gave out: walking covers the rest either way.
        travel = Done
      }

      return if (locomotion.stepToward(context, master)) Status.RUNNING else Status.FAILURE
    }

    override fun toString(): String = "CatchUp(travel=${travel != null})"
  }

  /** A finished journey, so [CatchUp] does not start another while its master is still far ahead. */
  private object Done : BtNode {
    override fun tick(context: BtContext): Status {
      return Status.SUCCESS
    }
  }

  companion object {
    /** Close enough to stop: well inside the leash, so a master taking a step does not set it off again. */
    const val ARRIVAL_TILES = 2L

    /** Further behind than this it travels: a walk across the map would take a pathfinding search per leg. */
    const val TRAVEL_TILES = 64L
  }
}
