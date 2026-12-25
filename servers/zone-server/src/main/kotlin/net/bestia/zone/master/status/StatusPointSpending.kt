package net.bestia.zone.master.status

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.protocol.OperationErrorProto
import net.bestia.zone.cluster.ghost.OwedToOwner
import net.bestia.zone.ecs.codec.ValueCodec
import net.bestia.zone.ecs.core.World
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.message.OperationErrorSMSG
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/**
 * Spends status points on a master. The node that simulates the master does it: it prices the points, and
 * it saves the master.
 */
@Component
class StatusPointSpending(
  private val service: InvestStatusPointService,
  private val outMessageProcessor: OutMessageProcessor,
) : OwedToOwner {

  override val kind = 11

  /** On the tick. */
  fun spend(world: World, accountId: Long, masterEntityId: EntityId, investments: List<StatusPointInvestment>) {
    if (world.isGhost(masterEntityId)) {
      world.oweToOwner(masterEntityId, StatusPointsDue(accountId, ArrayList(investments)))
      return
    }

    try {
      service.investStatusPoints(world, masterEntityId, investments)
    } catch (e: RuntimeException) {
      // The status window prices every "+" before it enables it, so this is a client bug or a master that is
      // not here. No message a player would read fits: it gets the generic code.
      LOG.warn { "Account $accountId sent ${investments.size} status point investment(s) that cannot be made: ${e.message}" }
      outMessageProcessor.sendToPlayer(accountId, OperationErrorSMSG(OperationErrorProto.OpError.MASTER_GENERAL_ERROR))
    }
  }

  override fun take(world: World, owed: (ghostId: EntityId, ownerNodeId: Int, payload: ByteArray) -> Unit) {
    world.takeOwed(StatusPointsDue::class).forEach { owed(it.entityId, it.ownerNodeId, ValueCodec.encode(it.due)) }
  }

  override fun give(world: World, entityId: EntityId, payload: ByteArray) {
    val due = ValueCodec.decode(payload) as StatusPointsDue

    spend(world, due.accountId, entityId, due.investments)
  }

  private companion object {
    val LOG = KotlinLogging.logger { }
  }
}
