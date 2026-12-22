package net.bestia.zone.cluster.handoff

import net.bestia.zone.cluster.ghost.GhostFeed
import net.bestia.zone.cluster.link.LinkPeer
import net.bestia.zone.cluster.link.LinkResponder
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.cluster.link.NodeLink
import net.bestia.zone.ecs.core.World
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.message.AccountTaskExecutor
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.persistence.PersistAndRemove
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component
import java.nio.ByteBuffer
import java.util.concurrent.CompletableFuture

/**
 * Finds the node that simulates a master. A master stays in the world for a while after its player left, and
 * while the player drives a bestia elsewhere, so the node a player selects it on may not be the one that has it.
 */
@Component
class MasterHolders(
  private val link: NodeLink,
  private val world: World,
  private val ghosts: GhostFeed,
  private val inbox: AccountTaskExecutor,
  private val jobs: AsyncJobExecutor,
) : LinkResponder {

  override val topic = LinkTopic.MASTER_HELD

  /** @return the node that simulates the master entity of [accountId], or null when no node that answers does */
  fun ask(accountId: Long, masterEntityId: EntityId): CompletableFuture<Int?> {
    val question = ByteBuffer.allocate(2 * Long.SIZE_BYTES).putLong(accountId).putLong(masterEntityId).array()
    val answers = link.connectedPeers().associate { it.nodeId to link.call(it.nodeId, LinkTopic.MASTER_HELD, question) }

    return CompletableFuture.allOf(*answers.values.toTypedArray()).handle { _, _ ->
      answers.entries.firstOrNull { (_, answer) -> runCatching { answer.join().single() == HELD }.getOrDefault(false) }?.key
    }
  }

  override fun answer(from: LinkPeer, payload: ByteArray): CompletableFuture<ByteArray> {
    val buffer = ByteBuffer.wrap(payload)
    val accountId = buffer.long
    val masterEntityId = buffer.long
    val answer = CompletableFuture<ByteArray>()

    world.post { look(this, from.nodeId, accountId, masterEntityId, answer) }

    return answer
  }

  private fun look(world: World, askedBy: Int, accountId: Long, id: EntityId, answer: CompletableFuture<ByteArray>) {
    val master = world.get(id, Master::class)
    val isHere = master != null && !world.isGhost(id) && world.get(id, Account::class)?.accountId == accountId

    when {
      !isHere -> answer.complete(byteArrayOf(NOT_HERE))

      // On its way out. The asker reads the master from the database next, so it hears only once it is written.
      world.has(id, PersistAndRemove::class) -> this.world.post {
        inbox.onSlowIo(accountId) { jobs.awaitPending(master!!.masterId) }.whenComplete { _, _ -> answer.complete(byteArrayOf(NOT_HERE)) }
      }

      else -> {
        // The asker judges what the player does by its master, so it gets the copy with the answer.
        ghosts.showNow(world, askedBy, id)
        answer.complete(byteArrayOf(HELD))
      }
    }
  }

  private companion object {
    const val HELD: Byte = 1
    const val NOT_HERE: Byte = 2
  }
}
