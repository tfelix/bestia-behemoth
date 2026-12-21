package net.bestia.zone.crafting.station

import net.bestia.protocol.OperationErrorProto.OpError
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.entity.ecs.PlayerStructureIdentity
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.prop.PlayerStructureRegistry
import net.bestia.zone.prop.PlayerStructureService
import net.bestia.zone.prop.PropInteraction
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/** Clicking a mining shaft opens its window, for its owner's master standing next to it. */
@Component
class MiningShaftInteraction(
  private val connections: ConnectionInfoService,
  private val structures: PlayerStructureRegistry,
  private val profiles: CrafterProfiles,
  private val shafts: MiningShaftSender,
) : PropInteraction {

  override val kind = StaticEntityKind.MINING_SHAFT
  override val checksReachItself = true

  override fun interact(world: World, actorId: EntityId, propId: EntityId): OpError? {
    val structureId = world.get(propId, PlayerStructureIdentity::class)?.structureId ?: return null
    val accountId = world.get(actorId, Account::class)?.accountId ?: return null
    val masterEntityId = connections.getSelectedMasterEntityId(accountId)

    val shaft = structures.of(structureId)?.takeIf { !it.isUnderConstruction } ?: return OpError.CRAFT_NOT_POSSIBLE
    val masterId = world.get(masterEntityId, Master::class)?.masterId
    val at = world.get(masterEntityId, Position::class)?.toVec3L()
    val isOwnerNearby = masterId == shaft.ownerMasterId &&
      at != null && at.distance(shaft.position) <= PlayerStructureService.RANGE_TILES
    if (!isOwnerNearby) return OpError.CRAFT_NOT_POSSIBLE

    profiles.remember(world, masterEntityId)
    shafts.send(shaft, opened = true)

    return null
  }
}
