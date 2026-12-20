package net.bestia.zone.cluster.handoff

import net.bestia.zone.cluster.link.LinkPeer
import net.bestia.zone.cluster.link.LinkReceiver
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.cluster.link.NodeLink
import net.bestia.zone.ecs.core.World
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.logout.ecs.LogoutElsewhere
import net.bestia.zone.util.EntityId
import org.springframework.context.annotation.Lazy
import org.springframework.stereotype.Component
import java.nio.ByteBuffer

/**
 * What a player does to its master while it drives a bestia on another node: the master is what logs out and
 * what leaves the world, and only the node that simulates it can do that.
 */
@Component
class MasterOrders(
  private val link: NodeLink,
  private val world: World,
  @Lazy private val taker: MasterOrderTaker,
  private val playIsOver: PlayIsOver,
) : LinkReceiver, LogoutElsewhere {

  override fun request(world: World, masterEntityId: EntityId, accountId: Long): Boolean {
    return send(world, masterEntityId, accountId, Kind.LOGOUT)
  }

  override fun cancel(world: World, masterEntityId: EntityId, accountId: Long) {
    send(world, masterEntityId, accountId, Kind.CANCEL_LOGOUT)
  }

  override fun ended(accountId: Long) {
    playIsOver.tell(accountId)
  }

  enum class Kind { LOGOUT, CANCEL_LOGOUT, PLAYER_LEFT }

  override val topic = LinkTopic.MASTER_ORDER

  /**
   * On the tick.
   *
   * @return false when the master lives in this world: the caller does it here
   */
  fun send(world: World, masterEntityId: EntityId, accountId: Long, order: Kind): Boolean {
    if (world.isAlive(masterEntityId) && !world.isGhost(masterEntityId)) return false

    // Without its copy this node does not know who simulates the master, so every node is told.
    val simulatedBy = world.ghostOwnerOf(masterEntityId)
    val nodes = if (simulatedBy != null) listOf(simulatedBy) else link.connectedPeers().map { it.nodeId }
    val payload = ByteBuffer.allocate(1 + 2 * Long.SIZE_BYTES).put(order.ordinal.toByte()).putLong(accountId).putLong(masterEntityId).array()
    nodes.forEach { link.send(it, LinkTopic.MASTER_ORDER, payload) }

    return true
  }

  override fun receive(from: LinkPeer, payload: ByteArray) {
    val buffer = ByteBuffer.wrap(payload)
    val order = Kind.entries[buffer.get().toInt()]
    val accountId = buffer.long
    val masterEntityId = buffer.long

    world.post {
      val isThatMaster = isAlive(masterEntityId) && !isGhost(masterEntityId) && has(masterEntityId, Master::class) &&
          get(masterEntityId, Account::class)?.accountId == accountId
      if (isThatMaster) taker.take(this, masterEntityId, order)
    }
  }
}
