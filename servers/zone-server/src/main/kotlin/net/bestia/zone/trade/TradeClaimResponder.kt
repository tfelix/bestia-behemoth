package net.bestia.zone.trade

import net.bestia.zone.cluster.link.LinkPeer
import net.bestia.zone.cluster.link.LinkResponder
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.ecs.codec.ValueCodec
import net.bestia.zone.persistence.AsyncJobExecutor
import org.springframework.stereotype.Component
import java.util.concurrent.CompletableFuture

@Component
class TradeClaimResponder(
  private val trades: TradeService,
  private val jobs: AsyncJobExecutor,
) : LinkResponder {

  override val topic = LinkTopic.TRADE_CLAIM

  override fun answer(from: LinkPeer, payload: ByteArray): CompletableFuture<ByteArray> {
    val claim = ValueCodec.decode(payload) as TradeClaim
    val answer = CompletableFuture<ByteArray>()

    // Off the link thread: the answer reads the master from the database.
    jobs.submit(claim.tradeId) {
      runCatching { ValueCodec.encode(trades.tieToDistantTrade(claim)) }
        .onSuccess(answer::complete)
        .onFailure(answer::completeExceptionally)
    }

    return answer
  }
}
