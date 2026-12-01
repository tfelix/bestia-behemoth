package net.bestia.zone.atonement

import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.zone.ecs.core.World
import net.bestia.zone.script.EntityScript
import net.bestia.zone.script.ScriptArgKeys
import net.bestia.zone.script.ScriptArgs
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/** A click on a Shrine of Atonement asks what atoning costs; the click the client sends once confirmed atones. */
@Component
class AtonementShrineScript(
  private val atonements: Atonements,
) : EntityScript {

  override fun onInteract(world: World, actorId: EntityId, entityId: EntityId): OpError? {
    return atonements.offer(world, actorId, entityId)
  }

  override fun onInteract(world: World, actorId: EntityId, entityId: EntityId, args: ScriptArgs): OpError? {
    if (args.text(ScriptArgKeys.ACTION) != ATONE) {
      return onInteract(world, actorId, entityId)
    }
    val playerBestiaId = args.long(ScriptArgKeys.PLAYER_BESTIA_ID) ?: return OpError.ATONEMENT_BESTIA_UNFIT

    return atonements.atone(world, actorId, entityId, playerBestiaId)
  }

  companion object {
    /** Mirrors the client's atonement dialog. */
    const val ATONE = "atone"
  }
}
