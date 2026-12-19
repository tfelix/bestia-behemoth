package net.bestia.zone.webclient

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.bus.BusFrame
import net.bestia.bus.RequestHandler
import net.bestia.bus.contract.BusReply
import net.bestia.bus.contract.BusRequest
import net.bestia.zone.cluster.link.LinkPeer
import net.bestia.zone.cluster.link.LinkResponder
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.cluster.link.NodeLink
import net.bestia.zone.cluster.presence.PlayersOfOtherNodes
import org.springframework.stereotype.Component
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/**
 * Answers a question of the api-server on the node that simulates the asking account. The api-server's directory
 * is up to a beat behind a handover, and an account it does not list is asked on any node; only the node that
 * simulates a master knows its bag, its place and its bestias as they are now.
 */
@Component
class RoutedRequests(
  private val dispatcher: WebClientRequestDispatcher,
  private val elsewhere: PlayersOfOtherNodes,
  private val link: NodeLink,
) : RequestHandler, LinkResponder {

  override val topic = LinkTopic.BUS_REQUEST

  /** On a bus worker thread, which may wait for the other node. */
  override fun handle(request: BusRequest): BusReply {
    val nodeId = elsewhere.nodeOf(request.accountId) ?: return dispatcher.handle(request)
    val waitMillis = (request.deadlineEpochMs - System.currentTimeMillis()).coerceIn(1, MAX_WAIT_MILLIS)

    return try {
      BusFrame.decodeReply(link.call(nodeId, LinkTopic.BUS_REQUEST, BusFrame.encode(request)).get(waitMillis, TimeUnit.MILLISECONDS))
    } catch (e: Exception) {
      // Not answered here instead: this node would say the master is not in the world.
      LOG.warn { "Node $nodeId did not answer ${request.query::class.simpleName} for account ${request.accountId}: ${e.message}" }
      BusReply.of(request.correlationId, BusReply.Status.BUSY)
    }
  }

  /** Never passed on again: a node that is asked by a node answers. */
  override fun answer(from: LinkPeer, payload: ByteArray): CompletableFuture<ByteArray> {
    // Off the link thread: a query reads the database and the world.
    return CompletableFuture.supplyAsync { BusFrame.encode(dispatcher.handle(BusFrame.decodeRequest(payload))) }
  }

  private companion object {
    val LOG = KotlinLogging.logger { }
    const val MAX_WAIT_MILLIS = 5_000L
  }
}
