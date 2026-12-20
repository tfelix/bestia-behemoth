package net.bestia.zone.cluster.handoff

import net.bestia.zone.cluster.link.LinkPeer
import net.bestia.zone.cluster.link.LinkResponder
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.ecs.core.World
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.identity.ecs.OwnedBestia
import org.springframework.context.annotation.Lazy
import org.springframework.stereotype.Component
import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.util.concurrent.CompletableFuture

/** The receiving side of [SessionSwitch]: takes the session of a player who wants to drive an entity that lives here. */
@Component
class SessionArrivals(
  private val world: World,
  private val played: PlayedSessions,
  @Lazy private val hooks: DrivenEntityHooks,
) : LinkResponder {

  override val topic = LinkTopic.SESSION_MOVE

  override fun answer(from: LinkPeer, payload: ByteArray): CompletableFuture<ByteArray> {
    val session = SessionImage.readFrom(DataInputStream(ByteArrayInputStream(payload)))
    val answer = CompletableFuture<ByteArray>()

    world.post {
      try {
        take(this, session, from.nodeId, answer)
      } catch (e: RuntimeException) {
        answer.completeExceptionally(e)
      }
    }

    return answer
  }

  /** On the tick. Asked twice it answers the same. */
  private fun take(world: World, session: SessionImage, fromNodeId: Int, answer: CompletableFuture<ByteArray>) {
    if (!holds(world, session) || !played.arrives(session, fromNodeId)) {
      answer.complete(byteArrayOf(REFUSED))
      return
    }

    played.settle(world, session).whenComplete { _, failure ->
      if (failure != null) {
        answer.completeExceptionally(failure)
        return@whenComplete
      }

      this.world.post {
        hooks.taken(this, session.accountId, session.activeEntityId)
        played.tellGateway(session)
        answer.complete(byteArrayOf(TAKEN))
      }
    }
  }

  /** Whether this node simulates the entity the player wants to drive, and it is the master's. */
  private fun holds(world: World, session: SessionImage): Boolean {
    val id = session.activeEntityId
    if (!world.isAlive(id) || world.isGhost(id)) return false
    if (id == session.masterEntityId) return world.has(id, Master::class)

    return world.get(id, OwnedBestia::class)?.masterId == session.masterId
  }

  companion object {
    const val TAKEN: Byte = 1
    const val REFUSED: Byte = 2
  }
}
