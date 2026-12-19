package net.bestia.zone.trade

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.cluster.link.LinkSelf
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.cluster.link.NodeLink
import net.bestia.zone.ecs.codec.ValueCodec
import net.bestia.zone.ecs.core.SnowflakeEntityIdGenerator
import net.bestia.zone.util.AccountId
import org.springframework.stereotype.Component
import java.nio.ByteBuffer
import java.util.concurrent.TimeUnit

/**
 * The link side of a trade between players of two nodes. The node of the player who asked hosts the trade: it
 * keeps the session. The other node keeps only "this account is in that trade" and sends on what its player does.
 */
@Component
class DistantTrades(
  private val link: NodeLink,
  private val self: LinkSelf,
) {

  /** A trade id carries the node that opened it, and that node hosts it to its end. */
  fun hostOf(tradeId: Long): Int {
    return SnowflakeEntityIdGenerator.nodeOf(tradeId)
  }

  fun isHostedElsewhere(tradeId: Long): Boolean {
    return hostOf(tradeId) != self.nodeId
  }

  /** Waits for the answer: the caller is a player's own lane, and the trade cannot open without it. */
  fun claim(nodeId: Int, claim: TradeClaim): TradeClaim.Answer {
    return try {
      val answer = link.call(nodeId, LinkTopic.TRADE_CLAIM, ValueCodec.encode(claim)).get(CLAIM_WAIT_SECONDS, TimeUnit.SECONDS)
      ValueCodec.decode(answer) as TradeClaim.Answer
    } catch (e: Exception) {
      LOG.warn(e) { "Node $nodeId did not answer the claim for trade ${claim.tradeId}" }
      // It may have tied the account all the same.
      release(nodeId, claim.tradeId, claim.accountId)
      TradeClaim.Answer.REFUSED
    }
  }

  fun release(nodeId: Int, tradeId: Long, accountId: AccountId) {
    val payload = ByteBuffer.allocate(2 * Long.SIZE_BYTES).putLong(tradeId).putLong(accountId).array()
    if (!link.send(nodeId, LinkTopic.TRADE_RELEASE, payload)) {
      LOG.warn { "Node $nodeId did not hear that trade $tradeId is over; account $accountId stays tied until it leaves" }
    }
  }

  fun sendToHost(command: TradeCommand) {
    if (!link.send(hostOf(command.tradeId), LinkTopic.TRADE_COMMAND, ValueCodec.encode(command))) {
      LOG.warn { "The node that hosts trade ${command.tradeId} did not take ${command::class.simpleName}" }
    }
  }

  private companion object {
    val LOG = KotlinLogging.logger { }
    const val CLAIM_WAIT_SECONDS = 2L
  }
}
