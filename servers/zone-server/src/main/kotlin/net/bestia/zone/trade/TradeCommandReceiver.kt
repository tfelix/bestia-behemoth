package net.bestia.zone.trade

import net.bestia.zone.cluster.link.LinkPeer
import net.bestia.zone.cluster.link.LinkReceiver
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.ecs.codec.ValueCodec
import net.bestia.zone.persistence.AsyncJobExecutor
import org.springframework.stereotype.Component

@Component
class TradeCommandReceiver(
  private val trades: TradeService,
  private val jobs: AsyncJobExecutor,
) : LinkReceiver {

  override val topic = LinkTopic.TRADE_COMMAND

  override fun receive(from: LinkPeer, payload: ByteArray) {
    val command = ValueCodec.decode(payload) as TradeCommand

    // One trade's commands in the order they came, off the link thread: most of them write to the database.
    jobs.submit(command.tradeId) { command.runOn(trades) }
  }
}
