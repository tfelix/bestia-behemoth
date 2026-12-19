package net.bestia.zone.worldevent

import net.bestia.zone.cluster.link.LinkPeer
import net.bestia.zone.cluster.link.LinkReceiver
import net.bestia.zone.cluster.link.LinkStream
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.cluster.link.LinkWatcher
import net.bestia.zone.cluster.link.NodeLink
import net.bestia.zone.ecs.codec.ValueCodec
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.worldevent.ProvinceSignalSnapshot.MasterAt
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.util.concurrent.ConcurrentHashMap

/**
 * Where the masters of the other nodes stand, a few seconds old. The node that directs the events counts the
 * players of a province and who holds an event's ground, wherever they are simulated.
 */
@Component
class MastersElsewhere(
  private val link: NodeLink,
  private val world: WorldView,
) : LinkReceiver, LinkWatcher {

  private class Places(val masterIds: LongArray, val names: Array<String>, val x: LongArray, val y: LongArray)

  private val byNode = ConcurrentHashMap<Int, List<MasterAt>>()

  override val topic = LinkTopic.MASTER_PLACES

  fun all(): List<MasterAt> {
    return byNode.values.flatten()
  }

  @Scheduled(fixedDelay = ROUND_MILLIS)
  fun round() {
    val peers = link.connectedPeers()
    if (peers.isEmpty()) return

    world.post {
      val here = ArrayList<MasterAt>()
      query(Master::class, Position::class).each { _ ->
        val master = get<Master>()
        val at = get<Position>()
        here += MasterAt(master.masterId, master.name, at.x.toDouble(), at.y.toDouble())
      }
      val payload = ValueCodec.encode(
        Places(
          LongArray(here.size) { here[it].masterId },
          Array(here.size) { here[it].name },
          LongArray(here.size) { here[it].x.toLong() },
          LongArray(here.size) { here[it].y.toLong() },
        )
      )
      peers.forEach { link.send(it.nodeId, LinkTopic.MASTER_PLACES, payload) }
    }
  }

  override fun receive(from: LinkPeer, payload: ByteArray) {
    val places = ValueCodec.decode(payload) as Places
    byNode[from.nodeId] = places.masterIds.indices.map {
      MasterAt(places.masterIds[it], places.names[it], places.x[it].toDouble(), places.y[it].toDouble())
    }
  }

  override fun peerLost(nodeId: Int, stream: LinkStream) {
    if (stream == LinkStream.REPLICATION) byNode.remove(nodeId)
  }

  private companion object {
    const val ROUND_MILLIS = 5_000L
  }
}
