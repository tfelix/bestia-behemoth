package net.bestia.zone.cluster.handoff

import net.bestia.zone.persistence.PersistAndRemove
import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.session.ConnectionInfoService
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
  private val sessions: ConnectionInfoService,
  @Lazy private val hooks: DrivenEntityHooks,
) : LinkResponder {

  /** Per account, the move that brought its session here. Read and written on the tick. */
  private val broughtBy = HashMap<Long, Long>()

  /** Moves that were taken back while their session was being set up. */
  private val takenBack = HashSet<Long>()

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
    val accountId = session.accountId
    if (broughtBy[accountId] == session.moveId && sessions.hasActiveSession(accountId)) {
      answer.complete(byteArrayOf(TAKEN))
      return
    }
    if (!holds(world, session) || !played.arrives(session, fromNodeId)) {
      answer.complete(byteArrayOf(REFUSED))
      return
    }
    hooks.claimed(world, session.activeEntityId)

    played.settle(world, session).whenComplete { _, failure ->
      this.world.post { settled(this, session, failure, answer) }
    }
  }

  private fun settled(world: World, session: SessionImage, failure: Throwable?, answer: CompletableFuture<ByteArray>) {
    if (takenBack.remove(session.moveId)) {
      played.abandon(session.accountId)
      answer.complete(byteArrayOf(REFUSED))
      return
    }
    if (failure != null) {
      answer.completeExceptionally(failure)
      return
    }

    broughtBy[session.accountId] = session.moveId
    hooks.taken(world, session.accountId, session.activeEntityId)
    played.tellGateway(session)
    answer.complete(byteArrayOf(TAKEN))
  }

  /** On the tick. The node that sent [moveId] plays the session again: it never heard that it was taken here. */
  fun cancel(world: World, accountId: Long, moveId: Long) {
    if (broughtBy[accountId] != moveId) {
      // Not here yet, or never: remembered for a setup that is under way.
      if (takenBack.size < MAX_REMEMBERED) takenBack += moveId
      return
    }

    broughtBy.remove(accountId)
    if (!sessions.hasActiveSession(accountId)) return

    LOG.warn { "The session of account $accountId is taken back by the node it came from" }
    hooks.released(world, accountId, sessions.getActiveEntityId(accountId))
    played.abandon(accountId)
  }

  /** Whether this node simulates the entity the player wants to drive, and it is the master's. */
  private fun holds(world: World, session: SessionImage): Boolean {
    val id = session.activeEntityId
    if (!world.isAlive(id) || world.isGhost(id) || world.has(id, PersistAndRemove::class)) return false
    if (id == session.masterEntityId) return world.has(id, Master::class)

    return world.get(id, OwnedBestia::class)?.masterId == session.masterId
  }

  companion object {
    const val TAKEN: Byte = 1
    const val REFUSED: Byte = 2

    private val LOG = KotlinLogging.logger { }

    /** A cancel for a move that never arrives is never used up. */
    private const val MAX_REMEMBERED = 10_000
  }
}
