package net.bestia.zone.prop.device

import net.bestia.protocol.OperationErrorProto.OpError
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.ecs.PlayerStructureIdentity
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.prop.PropInteraction
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.util.EntityId

/**
 * Clicking a device opens its window, for its owner's master, whoever the owner is driving. A device kind gets one
 * of these by naming its [kind]; the window and the checks are the same for all of them.
 */
abstract class DeviceInteraction(
  private val connections: ConnectionInfoService,
  private val devices: DeviceService,
) : PropInteraction {

  override val checksReachItself = true

  override fun interact(world: World, actorId: EntityId, propId: EntityId): OpError? {
    val structureId = world.get(propId, PlayerStructureIdentity::class)?.structureId ?: return null
    val accountId = world.get(actorId, Account::class)?.accountId ?: return null

    return devices.open(world, connections.getSelectedMasterEntityId(accountId), structureId)
  }
}
