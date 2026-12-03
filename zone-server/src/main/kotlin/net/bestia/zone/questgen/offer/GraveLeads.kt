package net.bestia.zone.questgen.offer

import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.observe.WorldTarget
import net.bestia.zone.fact.ecs.KnownFacts
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.message.OperationErrorSMSG
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/**
 * The grave of a relic's keeper lets a master join the race for it. Only a master who heard of the quest from a
 * giver may: a stranger reads a name on a stone and nothing more. On the tick.
 */
@Component
class GraveLeads(
  private val offers: QuestOffers,
  private val jobs: AsyncJobExecutor,
  private val out: OutMessageProcessor,
) {

  /** The plan [readerId] may join at the grave of [figure], or null. */
  fun leadFor(world: World, readerId: EntityId, figure: Int): Long? {
    val master = world.get(readerId, Master::class) ?: return null
    val lead = offers.leadAt(WorldTarget.grave(figure)) ?: return null
    val heardOfIt = world.get(readerId, KnownFacts::class)?.knows(lead.clue) == true
    if (!heardOfIt || offers.isHeldBy(lead.planId, master.masterId)) {
      return null
    }

    return lead.planId
  }

  /** Joins in a job; a refusal reaches the player as an error. */
  fun follow(world: World, readerId: EntityId, figure: Int, planId: Long): OpError? {
    if (leadFor(world, readerId, figure) != planId) {
      return OpError.REQUEST_REFUSED
    }
    val masterId = world.get(readerId, Master::class)?.masterId ?: return OpError.REQUEST_REFUSED
    val accountId = world.get(readerId, Account::class)?.accountId ?: return OpError.REQUEST_REFUSED

    jobs.submit(masterId) {
      offers.acceptAt(masterId, planId, WorldTarget.grave(figure))?.let { out.sendToPlayer(accountId, OperationErrorSMSG(it)) }
    }

    return null
  }
}
