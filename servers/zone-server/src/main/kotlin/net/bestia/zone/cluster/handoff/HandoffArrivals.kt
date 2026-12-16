package net.bestia.zone.cluster.handoff

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.cluster.OwnedCells
import net.bestia.zone.cluster.ghost.GhostMirror
import net.bestia.zone.cluster.link.LinkPeer
import net.bestia.zone.cluster.link.LinkResponder
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.ecs.codec.EntityCodec
import net.bestia.zone.ecs.core.World
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.persistence.EntityEpoch
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.stream.ChunkEntityVisibility
import net.bestia.zone.world.stream.ChunkSubscriptionService
import org.springframework.stereotype.Component
import java.util.concurrent.CompletableFuture

/** The receiving side of a handoff: takes an entity that walked onto this node's ground. */
@Component
class HandoffArrivals(
  private val world: World,
  private val owned: OwnedCells,
  private val codec: EntityCodec,
  private val mirror: GhostMirror,
  private val standing: ChunkEntityVisibility,
  private val subscriptions: ChunkSubscriptionService,
) : LinkResponder {

  override val topic = LinkTopic.HANDOFF

  override fun answer(from: LinkPeer, payload: ByteArray): CompletableFuture<ByteArray> {
    val offer = HandoffOffer.decode(payload)
    val answer = CompletableFuture<ByteArray>()

    world.post {
      try {
        answer.complete(take(this, offer).encode())
      } catch (e: RuntimeException) {
        LOG.error(e) { "Could not take entity ${offer.image.id} from node ${from.nodeId}" }
        answer.completeExceptionally(e)
      }
    }

    return answer
  }

  /** On the tick. Asked twice it answers the same: the sender asks again when the first answer got lost. */
  fun take(world: World, offer: HandoffOffer): HandoffAnswer {
    val id = offer.image.id
    if (!owned.ownsColumn(offer.chunkX, offer.chunkY)) return HandoffAnswer.NotMyGround

    val livesHere = world.isAlive(id) && !world.isGhost(id)
    if (!livesHere) {
      // Its ghost stood here until now. The entity itself takes its place.
      mirror.drop(world, id)
      codec.decode(world, offer.image)
      // So a write of the old node that is still on its way does not land over this node's writes.
      EntityEpoch.raise(world, id)
    }

    return HandoffAnswer.Taken(unseenOf(world, id, offer.viewers))
  }

  private fun unseenOf(world: World, id: EntityId, viewers: LongArray): LongArray {
    val at = world.get(id, Position::class)?.toVec3L() ?: return viewers
    val seeing = subscriptions.subscribersOf(standing.chunkAt(at))

    return viewers.filterNot { it in seeing }.toLongArray()
  }

  private companion object {
    val LOG = KotlinLogging.logger { }
  }
}
