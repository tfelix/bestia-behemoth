package net.bestia.zone.travel

import net.bestia.zone.ecs.core.World
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.movement.ClientLead
import net.bestia.zone.movement.ecs.Path
import net.bestia.zone.movement.ecs.Speed
import net.bestia.zone.navigation.NavigationService
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/**
 * Turns the next stretch towards an aim into steps over the ground as it is now.
 *
 * Searched again on [TravelConfig.repathInterval] even while a leg is walked, which is what lets a traveller
 * walk round a wall built in front of it. The new leg joins the walk ahead of where the traveller stands, see
 * [joinIndex], so the step under way is never lost.
 */
@Component
class LegRefiner(
  private val navigation: NavigationService,
  private val budget: TravelBudget,
  private val config: TravelConfig,
) {

  /**
   * A leg that ends on the aim is left alone: [net.bestia.zone.movement.ecs.MoveSystem] still refuses a step
   * somebody built a wall on, and the walk then runs out and is refined. Searching it again on the interval
   * would only replace a client's own first leg with an equally good one it never asked for.
   */
  fun isDue(journey: Journey, path: Path?, aim: Vec3L): Boolean {
    if (restsAfterFailure(journey)) return false
    if (path == null || path.isEmpty) return true

    val endsOnAim = path.lastWaypoint?.let { it.x == aim.x && it.y == aim.y } == true
    if (endsOnAim) return false

    return path.remainingSteps <= LOOKAHEAD_STEPS ||
      journey.secondsSinceRefined >= config.repathInterval.toMillis() / 1000f
  }

  /** Does nothing when this tick's searches are spent: the traveller keeps its leg and asks again next tick. */
  fun refineNextLeg(world: World, entity: EntityId, journey: Journey, position: Vec3L, aim: Vec3L) {
    if (!budget.trySpend()) return

    val path = world.get(entity, Path::class)?.takeUnless { it.isEmpty }
    val steps = path?.path.orEmpty()
    val joinAt = joinIndex(world, entity, journey, steps)
    val leg = legFrom(journey, steps.getOrNull(joinAt) ?: position, aim)

    journey.secondsSinceRefined = 0f
    if (leg.isEmpty()) return

    if (path == null) {
      world.add(entity, Path(leg.toMutableList())).answer(journey.click)
      return
    }

    // Only a different way is announced; the same way found again is not news to anyone watching.
    if (leg != steps.drop(joinAt + 1)) path.rerouteAfter(joinAt, leg)
    path.answer(journey.click)
  }

  /**
   * The waypoint the new leg goes on from: the tile being stepped onto, or for a player's click the furthest one
   * its client may already have walked to. That client runs a round trip ahead, and a way that leaves the walk
   * behind it would turn it back.
   */
  private fun joinIndex(world: World, entity: EntityId, journey: Journey, steps: List<Vec3L>): Int {
    if (journey.click == 0 || steps.isEmpty()) return 0

    val speed = world.get(entity, Speed::class)?.speed ?: return 0
    return ClientLead.tilesAt(speed).coerceAtMost(steps.lastIndex)
  }

  private fun legFrom(journey: Journey, from: Vec3L, aim: Vec3L): List<Vec3L> {
    val towards = navigation.withinSearchSpan(from, aim)
    val found = navigation.pathOutsideBudget(from, towards)
    journey.failedSearches = if (found == null) journey.failedSearches + 1 else 0

    return found ?: navigation.stepsToward(from, towards, LOOKAHEAD_STEPS)
  }

  /** A search that finds nothing looks at all the ground in reach, so it costs the most. It is rarely better a tick later. */
  private fun restsAfterFailure(journey: Journey): Boolean {
    val rest = (journey.failedSearches * REST_SECONDS_PER_FAILURE).coerceAtMost(MAX_REST_SECONDS)
    return journey.secondsSinceRefined < rest
  }

  private companion object {
    /** Refined this many steps before the leg runs out, so the walk never pauses between legs. */
    const val LOOKAHEAD_STEPS = 6

    const val REST_SECONDS_PER_FAILURE = 0.25f
    const val MAX_REST_SECONDS = 1f
  }
}
