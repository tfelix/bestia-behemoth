package net.bestia.zone.cluster.handoff

import net.bestia.zone.cluster.link.LinkPeer
import net.bestia.zone.cluster.link.LinkReceiver
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.cluster.link.NodeLink
import net.bestia.zone.message.AccountTaskExecutor
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.session.PlayersElsewhere
import org.springframework.context.annotation.Lazy
import org.springframework.stereotype.Component
import java.nio.ByteBuffer

/**
 * Ends the session of a master that logged out, on the node that holds it. That is another node than the
 * master's while the player drives a bestia there.
 */
@Component
class PlayIsOver(
  private val link: NodeLink,
  private val sessions: ConnectionInfoService,
  private val elsewhere: PlayersElsewhere,
  private val inbox: AccountTaskExecutor,
  @Lazy private val taker: MasterOrderTaker,
) : LinkReceiver {

  override val topic = LinkTopic.PLAY_IS_OVER

  fun end(accountId: Long) {
    if (sessions.hasActiveSession(accountId)) {
      endHere(accountId)
      return
    }

    val playsOn = elsewhere.nodeOf(accountId) ?: return
    link.send(playsOn, LinkTopic.PLAY_IS_OVER, ByteBuffer.allocate(Long.SIZE_BYTES).putLong(accountId).array())
  }

  override fun receive(from: LinkPeer, payload: ByteArray) {
    endHere(ByteBuffer.wrap(payload).long)
  }

  /** Through the inbox, so it is over before the client's next master select is handled. */
  private fun endHere(accountId: Long) {
    inbox.onSessionChange(accountId) { taker.playIsOver(accountId) }
  }
}
