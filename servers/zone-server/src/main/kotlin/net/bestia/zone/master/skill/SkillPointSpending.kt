package net.bestia.zone.master.skill

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.protocol.OperationErrorProto
import net.bestia.zone.cluster.ghost.OwedToOwner
import net.bestia.zone.ecs.codec.ValueCodec
import net.bestia.zone.ecs.core.World
import net.bestia.zone.message.OperationErrorSMSG
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/** Spends skill points on a master. The node that simulates the master does it, and tells the player the new list. */
@Component
class SkillPointSpending(
  private val service: MasterSkillTreeService,
  private val skillLists: MasterSkillListBuilder,
  private val outMessageProcessor: OutMessageProcessor,
) : OwedToOwner {

  override val kind = 12

  /** On the tick. */
  fun spend(world: World, accountId: Long, masterEntityId: EntityId, investments: List<SkillPointInvestment>) {
    if (world.isGhost(masterEntityId)) {
      world.oweToOwner(masterEntityId, SkillPointsDue(accountId, ArrayList(investments)))
      return
    }

    service.investSkillPoints(world, accountId, masterEntityId, investments)

    // The merged skill list is not part of the component sync, so nothing else sends the client a new one.
    outMessageProcessor.sendToPlayer(accountId, SkillListSMSG(masterEntityId, skillLists.entriesFor(world, masterEntityId)))
  }

  override fun take(world: World, owed: (ghostId: EntityId, ownerNodeId: Int, payload: ByteArray) -> Unit) {
    world.takeOwed(SkillPointsDue::class).forEach { owed(it.entityId, it.ownerNodeId, ValueCodec.encode(it.due)) }
  }

  override fun give(world: World, entityId: EntityId, payload: ByteArray) {
    val due = ValueCodec.decode(payload) as SkillPointsDue

    try {
      spend(world, due.accountId, entityId, due.investments)
    } catch (e: RuntimeException) {
      // Here no handler stands between this and the tick.
      LOG.warn { "Account ${due.accountId} sent a skill point investment that cannot be made: ${e.message}" }
      outMessageProcessor.sendToPlayer(due.accountId, OperationErrorSMSG(OperationErrorProto.OpError.MASTER_GENERAL_ERROR))
    }
  }

  private companion object {
    val LOG = KotlinLogging.logger { }
  }
}
