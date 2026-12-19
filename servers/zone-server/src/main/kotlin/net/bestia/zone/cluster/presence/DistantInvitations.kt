package net.bestia.zone.cluster.presence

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

/** Answers an invitation on a node that did not make it: the invited player may play anywhere. */
@Component
class DistantInvitations(
  private val link: NodeLink,
  private val self: LinkSelf,
) {

  /** Waits for the answer: the caller is the invited player's own lane. */
  fun take(kind: Int, accountId: AccountId, invitationId: Long): Any? {
    val madeOn = SnowflakeEntityIdGenerator.nodeOf(invitationId)
    if (madeOn == self.nodeId) return null

    val payload = ByteBuffer.allocate(Int.SIZE_BYTES + 2 * Long.SIZE_BYTES).putInt(kind).putLong(accountId).putLong(invitationId)

    return try {
      ValueCodec.decode(link.call(madeOn, LinkTopic.INVITATION_TAKE, payload.array()).get(WAIT_SECONDS, TimeUnit.SECONDS))
    } catch (e: Exception) {
      LOG.warn(e) { "Node $madeOn did not hand out invitation $invitationId" }
      null
    }
  }

  private companion object {
    val LOG = KotlinLogging.logger { }
    const val WAIT_SECONDS = 2L
  }
}
