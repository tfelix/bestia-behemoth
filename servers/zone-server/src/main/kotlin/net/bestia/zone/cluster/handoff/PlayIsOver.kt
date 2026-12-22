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
 * A master that logged out while its player drove a bestia on another node: that node holds the session, and
 * has to end it.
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

  /** Tells the node [accountId] plays on, if that is not this one. */
  fun tell(accountId: Long) {
    if (sessions.hasActiveSession(accountId)) return

    val playsOn = elsewhere.nodeOf(accountId) ?: return
    link.send(playsOn, LinkTopic.PLAY_IS_OVER, ByteBuffer.allocate(Long.SIZE_BYTES).putLong(accountId).array())
  }

  override fun receive(from: LinkPeer, payload: ByteArray) {
    val accountId = ByteBuffer.wrap(payload).long

    inbox.onSessionChange(accountId) { taker.playIsOver(accountId) }
  }
}
