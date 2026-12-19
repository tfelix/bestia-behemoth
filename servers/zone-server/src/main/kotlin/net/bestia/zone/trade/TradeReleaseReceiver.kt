package net.bestia.zone.trade

import net.bestia.zone.cluster.link.LinkPeer
import net.bestia.zone.cluster.link.LinkReceiver
import net.bestia.zone.cluster.link.LinkStream
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.cluster.link.LinkWatcher
import org.springframework.stereotype.Component
import java.nio.ByteBuffer

@Component
class TradeReleaseReceiver(
  private val trades: TradeService,
) : LinkReceiver, LinkWatcher {

  override val topic = LinkTopic.TRADE_RELEASE

  override fun receive(from: LinkPeer, payload: ByteArray) {
    val buffer = ByteBuffer.wrap(payload)
    val tradeId = buffer.long

    trades.untieFromDistantTrade(tradeId, accountId = buffer.long)
  }

  /** A host that is gone will never say that its trades are over. */
  override fun peerLost(nodeId: Int, stream: LinkStream) {
    if (stream == LinkStream.CALLS) trades.untieFromTradesOf(nodeId)
  }
}
