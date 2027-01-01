package net.bestia.zone.cluster.watch

import net.bestia.zone.cluster.link.LinkStream
import net.bestia.zone.cluster.link.LinkWatcher
import net.bestia.zone.cluster.relay.RelayMessage
import net.bestia.zone.cluster.relay.RoutingOutMessageHandler
import net.bestia.zone.config.SchedulingConfig
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.VanishEntitySMSG
import net.bestia.zone.message.EntityUpdate
import net.bestia.zone.message.StateBatchSMSG
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

/**
 * The viewer's side when the owner of watched chunks is lost. Its entities leave the players' screens, the
 * terrain stays. Once the owner is back it is told the watches anew and shows what stands there now.
 */
@Component
class LostOwners(
  private val shown: ShownEntities,
  private val sender: ChunkWatchSender,
  private val clients: RoutingOutMessageHandler,
  private val world: World,
) : LinkWatcher {

  override fun peerLost(nodeId: Int, stream: LinkStream) {
    if (stream != LinkStream.REPLICATION) return

    for ((accountId, entityIds) in shown.takeOf(nodeId)) {
      val vanished = entityIds.map { EntityUpdate(it, listOf(VanishEntitySMSG(it, VanishEntitySMSG.VanishKind.OUT_OF_SIGHT))) }
      val frame = StateBatchSMSG(OUTSIDE_THE_TICK, vanished).toBnetEnvelope().toByteArray()

      // The way the owner's own frames go, so it reaches a client on a gateway too.
      clients.passOn(RelayMessage.ToClients(longArrayOf(accountId), listOf(frame), skipBusy = false))
    }

    world.post { sender.ownerIsBehind(nodeId) }
  }

  @Scheduled(fixedDelay = TELL_AGAIN_MILLIS, scheduler = SchedulingConfig.CLUSTER_CLOCKS)
  fun tellAgain() {
    world.post { sender.tellAgain() }
  }

  private companion object {
    const val TELL_AGAIN_MILLIS = 1_000L

    /** What a state batch carries as its tick when it does not come from the tick's sync. */
    const val OUTSIDE_THE_TICK = 0L
  }
}
