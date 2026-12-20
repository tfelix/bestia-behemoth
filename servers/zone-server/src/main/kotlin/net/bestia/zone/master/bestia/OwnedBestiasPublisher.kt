package net.bestia.zone.master.bestia

import net.bestia.zone.account.AvailableBestiaSlotService
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.cluster.link.NodeLink
import net.bestia.zone.session.PlayersElsewhere
import net.bestia.zone.master.BestiaInfoFactory
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.session.NoActiveSessionException
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.util.AccountId
import org.springframework.stereotype.Component
import java.nio.ByteBuffer

/**
 * Tells a player which bestia they own now. Reads the database, so never call it on the tick thread.
 */
@Component
class OwnedBestiasPublisher(
  private val connectionInfoService: ConnectionInfoService,
  private val bestiaInfoFactory: BestiaInfoFactory,
  private val bestiaSlots: AvailableBestiaSlotService,
  private val outMessageProcessor: OutMessageProcessor,
  private val elsewhere: PlayersElsewhere,
  private val link: NodeLink,
) {

  /** For whoever changed the list: the player may play on another node, which then sends it. */
  fun publish(accountId: AccountId) {
    if (connectionInfoService.hasActiveSession(accountId)) {
      publishHere(accountId)
      return
    }

    // Nobody plays it anywhere: the list goes out with the next master selection instead.
    val playsOn = elsewhere.nodeOf(accountId) ?: return
    link.send(playsOn, LinkTopic.OWNED_BESTIAS_CHANGED, ByteBuffer.allocate(Long.SIZE_BYTES).putLong(accountId).array())
  }

  /** Sends nothing to an account that does not play on this node. */
  fun publishHere(accountId: AccountId) {
    val masterId = try {
      connectionInfoService.getMasterId(accountId)
    } catch (_: NoActiveSessionException) {
      return
    }

    val owned = connectionInfoService.getOwnedEntitiesByMaster(accountId, masterId)
    val infos = bestiaInfoFactory.ofMaster(masterId, owned)

    outMessageProcessor.sendToPlayer(accountId, OwnedBestiasSMSG(infos, bestiaSlots.getTotalSlotCount(accountId)))
  }
}
