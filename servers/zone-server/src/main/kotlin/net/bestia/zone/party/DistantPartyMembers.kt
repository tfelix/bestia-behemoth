package net.bestia.zone.party

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.cluster.link.LinkPeer
import net.bestia.zone.cluster.link.LinkResponder
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.cluster.link.NodeLink
import net.bestia.zone.cluster.presence.PlayersOfOtherNodes
import net.bestia.zone.ecs.codec.ValueCodec
import org.springframework.context.annotation.Lazy
import org.springframework.stereotype.Component
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/** Asks the node a party member plays on for its place and vitals, and answers that for the members here. */
@Component
class DistantPartyMembers(
  private val elsewhere: PlayersOfOtherNodes,
  private val link: NodeLink,
  @Lazy private val rosters: PartyRosterPublisher,
) : LinkResponder {

  override val topic = LinkTopic.PARTY_MEMBER_LIVE

  /** Waits for the answer: a roster is built off the tick. Null when the member plays on no other node. */
  fun liveOf(row: PartyRosterReader.MemberRow): PartyMemberLive? {
    if (elsewhere.masterOf(row.accountId) != row.masterId) return null
    val nodeId = elsewhere.nodeOf(row.accountId) ?: return null

    return try {
      val answer = link.call(nodeId, LinkTopic.PARTY_MEMBER_LIVE, ValueCodec.encode(row)).get(WAIT_SECONDS, TimeUnit.SECONDS)
      ValueCodec.decode(answer) as PartyMemberLive?
    } catch (e: Exception) {
      LOG.warn(e) { "Node $nodeId did not tell about party member ${row.masterId}" }
      null
    }
  }

  override fun answer(from: LinkPeer, payload: ByteArray): CompletableFuture<ByteArray> {
    val row = ValueCodec.decode(payload) as PartyRosterReader.MemberRow

    // Off the link thread: the answer reads the world.
    return CompletableFuture.supplyAsync { ValueCodec.encode(rosters.liveOf(row)) }
  }

  private companion object {
    val LOG = KotlinLogging.logger { }
    const val WAIT_SECONDS = 2L
  }
}
