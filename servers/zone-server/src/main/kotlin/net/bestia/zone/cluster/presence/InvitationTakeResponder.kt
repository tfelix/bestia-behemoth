package net.bestia.zone.cluster.presence

import net.bestia.zone.cluster.link.LinkPeer
import net.bestia.zone.cluster.link.LinkResponder
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.ecs.codec.ValueCodec
import org.springframework.stereotype.Component
import java.nio.ByteBuffer
import java.util.concurrent.CompletableFuture

@Component
class InvitationTakeResponder(
  desks: List<InvitationDesk>,
) : LinkResponder {

  private val deskOf = desks.associateBy { it.kind }

  override val topic = LinkTopic.INVITATION_TAKE

  override fun answer(from: LinkPeer, payload: ByteArray): CompletableFuture<ByteArray> {
    val buffer = ByteBuffer.wrap(payload)
    val desk = deskOf[buffer.int]
    val taken = desk?.takeForOtherNode(accountId = buffer.long, invitationId = buffer.long)

    return CompletableFuture.completedFuture(ValueCodec.encode(taken))
  }
}
