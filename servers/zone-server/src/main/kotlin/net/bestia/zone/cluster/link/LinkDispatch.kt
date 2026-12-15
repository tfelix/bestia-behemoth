package net.bestia.zone.cluster.link

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.cluster.ClusterConfig
import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.SmartInitializingSingleton
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.stereotype.Component
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * Hands the frames of other nodes to this node's receivers and responders, and the answers to the calls that
 * wait for them. The same for every kind of link.
 */
@Component
class LinkDispatch private constructor(
  receivers: Lazy<List<LinkReceiver>>,
  responders: Lazy<List<LinkResponder>>,
  watchers: Lazy<List<LinkWatcher>>,
  private val cluster: ClusterConfig,
  private val traffic: LinkTraffic,
) : SmartInitializingSingleton {

  constructor(
    receivers: List<LinkReceiver>,
    responders: List<LinkResponder>,
    cluster: ClusterConfig,
    traffic: LinkTraffic,
    watchers: List<LinkWatcher> = emptyList(),
  ) : this(lazyOf(receivers), lazyOf(responders), lazyOf(watchers), cluster, traffic)

  /** Asked for late: a receiver often sends on the link, and the link needs this bean first. */
  @Autowired
  constructor(
    receivers: ObjectProvider<LinkReceiver>,
    responders: ObjectProvider<LinkResponder>,
    watchers: ObjectProvider<LinkWatcher>,
    cluster: ClusterConfig,
    traffic: LinkTraffic,
  ) : this(
    lazy { receivers.orderedStream().toList() },
    lazy { responders.orderedStream().toList() },
    lazy { watchers.orderedStream().toList() },
    cluster,
    traffic,
  )

  private val receiverOf by lazy { onePerTopic(receivers.value) { it.topic } }
  private val responderOf by lazy { onePerTopic(responders.value) { it.topic } }
  private val watchers by watchers

  /** So two beans for one topic stop the boot and not the first message. */
  override fun afterSingletonsInstantiated() {
    receiverOf
    responderOf
  }

  private val waiting = ConcurrentHashMap<Long, WaitingCall>()

  /** Only this node reads its call numbers, so they need not differ between nodes. */
  private val callNumber = AtomicLong()

  fun openCall(to: Int, topic: LinkTopic): OpenCall {
    val id = callNumber.incrementAndGet()
    val answer = CompletableFuture<ByteArray>()

    waiting[id] = WaitingCall(to, topic.stream, answer)
    answer.orTimeout(cluster.link.callTimeout.toMillis(), TimeUnit.MILLISECONDS).whenComplete { _, failure ->
      waiting.remove(id)
      if (failure != null) traffic.callFailed()
    }
    return OpenCall(id, answer)
  }

  fun fail(call: OpenCall, reason: String) {
    call.answer.completeExceptionally(LinkCallFailedException(reason))
  }

  /** The connection of [stream] to [nodeId] is gone, and with it every answer still on the way. */
  fun peerLost(nodeId: Int, stream: LinkStream) {
    for (call in waiting.values) {
      if (call.to != nodeId || call.stream != stream) continue

      call.answer.completeExceptionally(LinkCallFailedException("The connection to node $nodeId was lost"))
    }

    for (watcher in watchers) {
      try {
        watcher.peerLost(nodeId, stream)
      } catch (e: Exception) {
        LOG.error(e) { "Could not tell ${watcher.javaClass.simpleName} that node $nodeId is gone" }
      }
    }
  }

  /** @param reply sends the answer to a request back to [from] */
  fun received(from: LinkPeer, frame: LinkFrame, reply: (LinkFrame.Response) -> Unit) {
    when (frame) {
      is LinkFrame.Message -> hand(from, frame)
      is LinkFrame.Request -> answer(from, frame, reply)
      is LinkFrame.Response -> complete(from, frame)
    }
  }

  private fun hand(from: LinkPeer, message: LinkFrame.Message) {
    val receiver = receiverOf[message.topic]
    if (receiver == null) {
      LOG.warn { "Node ${from.nodeId} sent ${message.topic}, which nothing here receives" }
      return
    }

    try {
      receiver.receive(from, message.payload)
    } catch (e: Exception) {
      LOG.error(e) { "Could not take ${message.topic} from node ${from.nodeId}" }
    }
  }

  private fun answer(from: LinkPeer, request: LinkFrame.Request, reply: (LinkFrame.Response) -> Unit) {
    val responder = responderOf[request.topic]
    if (responder == null) {
      reply(refusal(request, "Nothing answers ${request.topic} on this node"))
      return
    }

    val answer = try {
      responder.answer(from, request.payload)
    } catch (e: Exception) {
      CompletableFuture.failedFuture(e)
    }
    answer.whenComplete { payload, failure ->
      if (failure == null) {
        reply(LinkFrame.Response(request.callId, failure = null, payload))
      } else {
        LOG.error(failure) { "Could not answer ${request.topic} from node ${from.nodeId}" }
        reply(refusal(request, failure.message ?: failure.javaClass.simpleName))
      }
    }
  }

  private fun refusal(request: LinkFrame.Request, reason: String): LinkFrame.Response {
    return LinkFrame.Response(request.callId, reason, ByteArray(0))
  }

  private fun complete(from: LinkPeer, response: LinkFrame.Response) {
    // A late answer finds no call, and only the node that was asked may answer.
    val call = waiting[response.callId]?.takeIf { it.to == from.nodeId } ?: return

    if (response.failure == null) {
      call.answer.complete(response.payload)
    } else {
      call.answer.completeExceptionally(LinkCallFailedException("Node ${from.nodeId} refused: ${response.failure}"))
    }
  }

  private fun <T> onePerTopic(beans: List<T>, topicOf: (T) -> LinkTopic): Map<LinkTopic, T> {
    val byTopic = beans.groupBy(topicOf)
    val contested = byTopic.filterValues { it.size > 1 }.keys
    require(contested.isEmpty()) { "More than one bean takes the link topics $contested" }

    return byTopic.mapValues { it.value.single() }
  }

  class OpenCall(val id: Long, val answer: CompletableFuture<ByteArray>)

  private class WaitingCall(val to: Int, val stream: LinkStream, val answer: CompletableFuture<ByteArray>)

  private companion object {
    private val LOG = KotlinLogging.logger { }
  }
}
