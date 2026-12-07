package net.bestia.zone.blackboard

import net.bestia.zone.battle.ecs.level.Level
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.postal.parcel.RouteDanger
import org.springframework.stereotype.Component
import java.time.Duration

/**
 * What a Transport or a Bodyguard to a town would ask, before it is posted: the road, the shortest and the suggested
 * job time, its danger level, the collateral a signer pledges and the EXP it pays. Off the tick.
 */
@Component
class CommissionQuotes(
  private val routes: RouteDanger,
  private val commissionExp: CommissionExp,
  private val itemTemplates: ItemTemplateRegistry,
  private val world: WorldView,
  private val config: BlackboardConfig,
) {

  data class Quote(
    val destination: Int,
    val km: Double,
    /** The shortest job time the board takes: the road at walking pace. */
    val shortestJob: Duration,
    val suggestedJob: Duration,
    val dangerLevel: Int,
    val collateral: Long,
    val exp: Int,
  )

  /** Null when there is no road from the board's town to [request]'s destination. */
  fun quote(visit: BoardVisit, request: BlackboardRequest.Quote): Quote? {
    val origin = visit.settlement?.takeIf { it != request.destination } ?: return null
    val route = routes.between(origin, request.destination) ?: return null
    val transport = request.kind == CommissionKind.TRANSPORT
    val itemId = request.itemId

    val subjectLevel = if (transport && itemId != null) {
      itemTemplates.baseLevelOf(itemId) ?: 1
    } else {
      world.read { get(visit.masterEntityId, Level::class)?.level } ?: 1
    }
    val weight = if (transport && itemId != null) (itemTemplates.weightOf(itemId) ?: 0) * request.amount else 0
    val effort = route.walkingTime.seconds * (1.0 + weight.toDouble() / config.transportHeavyWeight)

    return Quote(
      destination = request.destination,
      km = route.km,
      shortestJob = route.walkingTime,
      suggestedJob = route.walkingTime.multipliedBy(SUGGESTED_FACTOR),
      dangerLevel = route.dangerLevel,
      collateral = BlackboardFees.collateralFor(subjectLevel, request.reward, config),
      exp = commissionExp.estimate(route.dangerLevel, effort),
    )
  }

  private companion object {
    /** The design's suggestion: twice the walk, for the detours and the fights on the way. */
    const val SUGGESTED_FACTOR = 2L
  }
}
