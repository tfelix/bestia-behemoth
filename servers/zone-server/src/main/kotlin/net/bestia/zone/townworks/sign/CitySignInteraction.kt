package net.bestia.zone.townworks.sign

import net.bestia.protocol.OperationErrorProto.OpError
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.prop.PropInteraction
import net.bestia.zone.script.ScriptArgs
import net.bestia.zone.settlement.TownRegistry
import net.bestia.zone.settlement.TownService
import net.bestia.zone.settlement.ecs.CitySign
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/**
 * A click on a player town's city sign: a plain one opens the town's own window, one asking for its works opens
 * the works its people fund, the gold toward the town's next level.
 */
@Component
class CitySignInteraction(
  private val towns: TownService,
  private val registry: TownRegistry,
  private val works: TownSignInteraction,
) : PropInteraction {

  override val kind = StaticEntityKind.CITY_SIGN
  override val checksReachItself = true

  override fun interact(world: World, actorId: EntityId, propId: EntityId): OpError? {
    return towns.openSign(world, actorId, propId)
  }

  override fun interact(world: World, actorId: EntityId, propId: EntityId, args: ScriptArgs): OpError? {
    val request = TownSignRequest.parse(args) ?: return works.refuseForged(actorId, args)
    if (request == TownSignRequest.Open) return towns.openSign(world, actorId, propId)

    val town = world.get(propId, CitySign::class)?.let { registry.of(it.townId) }?.takeIf { it.isStanding }
      ?: return OpError.SETTLEMENT_OUT_OF_RANGE
    if (!works.isInReach(world, actorId, propId)) return OpError.SETTLEMENT_OUT_OF_RANGE

    return works.serve(world, actorId, propId, town.settlementIndex, town.name, request)
  }
}
