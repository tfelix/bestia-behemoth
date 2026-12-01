package net.bestia.zone.faction.temple

import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.zone.ecs.core.World
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.item.script.ItemScript
import net.bestia.zone.message.OperationErrorSMSG
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.script.ScriptArgs
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/** The Temple Road Scroll walks the Temple Road for one who has not learned it: once, to the nearest own temple. */
@Component
class TempleRoadScrollScript(
  private val services: TempleServices,
  private val out: OutMessageProcessor,
) : ItemScript {

  override val itemId: Long = ITEM_ID

  override fun execute(world: World, userId: EntityId, args: ScriptArgs): Boolean {
    if (services.walkTempleRoad(world, userId)) {
      return true
    }
    world.get(userId, Account::class)?.let { out.sendToPlayer(it.accountId, OperationErrorSMSG(OpError.TEMPLE_NONE)) }

    return false
  }

  companion object {
    /** `temple_road_scroll` in items.yml. */
    const val ITEM_ID = 804L
  }
}
