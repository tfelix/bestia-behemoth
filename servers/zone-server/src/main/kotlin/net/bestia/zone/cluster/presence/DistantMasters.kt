package net.bestia.zone.cluster.presence

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.cluster.link.LinkPeer
import net.bestia.zone.cluster.link.LinkReceiver
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.cluster.link.NodeLink
import net.bestia.zone.ecs.codec.ValueCodec
import net.bestia.zone.ecs.core.Component
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.session.NoActiveSessionException
import net.bestia.zone.util.AccountId
import org.springframework.stereotype.Component as SpringComponent
import kotlin.reflect.KClass

/**
 * Changes a component on a master that another node simulates: what a party or a guild is to its member lives
 * on the member's master, and the change is made where the leader plays. The database has it already, so a
 * patch that gets lost is repaired at the member's next login.
 */
@SpringComponent
class DistantMasters(
  private val elsewhere: PlayersOfOtherNodes,
  private val link: NodeLink,
  private val sessions: ConnectionInfoService,
  private val world: WorldView,
) : LinkReceiver {

  override val topic = LinkTopic.MASTER_PATCH

  /** @return false when the master is not played on another node */
  fun give(accountId: AccountId, masterId: Long, component: Component): Boolean {
    return send(MasterPatch(accountId, masterId, component, removed = null))
  }

  /** @return false when the master is not played on another node */
  fun takeAway(accountId: AccountId, masterId: Long, type: KClass<out Component>): Boolean {
    return send(MasterPatch(accountId, masterId, component = null, removed = type.java.name))
  }

  private fun send(patch: MasterPatch): Boolean {
    if (elsewhere.masterOf(patch.accountId) != patch.masterId) return false
    val nodeId = elsewhere.nodeOf(patch.accountId) ?: return false

    if (!link.send(nodeId, LinkTopic.MASTER_PATCH, ValueCodec.encode(patch))) {
      LOG.warn { "Node $nodeId did not take a change for master ${patch.masterId}; it shows at the next login" }
    }

    return true
  }

  override fun receive(from: LinkPeer, payload: ByteArray) {
    val patch = ValueCodec.decode(payload) as MasterPatch
    if (!sessions.isPlaying(patch.accountId, patch.masterId)) return

    val entityId = try {
      sessions.getSelectedMasterEntityId(patch.accountId)
    } catch (_: NoActiveSessionException) {
      return
    }

    world.post {
      if (!isAlive(entityId) || isGhost(entityId)) return@post

      patch.component?.let { add(entityId, it) }
      patch.removed?.let { remove(entityId, typeOf(it)) }
    }
  }

  @Suppress("UNCHECKED_CAST")
  private fun typeOf(className: String): KClass<out Component> {
    return Class.forName(className).kotlin as KClass<out Component>
  }

  private companion object {
    val LOG = KotlinLogging.logger { }
  }
}
