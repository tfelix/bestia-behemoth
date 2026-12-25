package net.bestia.zone.cluster.handoff

import net.bestia.zone.cluster.ghost.GhostFeed
import net.bestia.zone.cluster.link.LinkPeer
import net.bestia.zone.cluster.link.LinkResponder
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.cluster.link.NodeLink
import net.bestia.zone.ecs.core.World
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.persistence.PersistAndRemove
import net.bestia.zone.persistence.PersistAndRemoveSystem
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
  private val leaving: PersistAndRemoveSystem,
  private val jobs: AsyncJobExecutor,
) : LinkResponder {

  override val topic = LinkTopic.MASTER_HELD

  /**
   * Fails when a connected node does not answer and no other one has the master: it may be the one that does, and
   * loading the master a second time would put it into the world twice.
   *
   * @return the node that simulates the master entity of [accountId], or null when none does
   */
  fun ask(accountId: Long, masterId: Long, masterEntityId: EntityId): CompletableFuture<Int?> {
    val question = ByteBuffer.allocate(3 * Long.SIZE_BYTES).putLong(accountId).putLong(masterId).putLong(masterEntityId).array()
    val answers = link.connectedPeers().associate { it.nodeId to link.call(it.nodeId, LinkTopic.MASTER_HELD, question) }

    return CompletableFuture.allOf(*answers.values.toTypedArray()).handle { _, failure ->
      val given = answers.filterValues { !it.isCompletedExceptionally }
      val holder = given.entries.firstOrNull { (_, answer) -> answer.join().single() == HELD }?.key
      if (holder == null && failure != null) {
        throw IllegalStateException("A node did not say whether it holds master $masterId", failure)
      }
      holder
    }
  }

  override fun answer(from: LinkPeer, payload: ByteArray): CompletableFuture<ByteArray> {
    val buffer = ByteBuffer.wrap(payload)
    val accountId = buffer.long
    val masterId = buffer.long
    val masterEntityId = buffer.long
    val answer = CompletableFuture<ByteArray>()

    world.post { look(this, from.nodeId, accountId, masterId, masterEntityId, answer) }

    return answer
  }

  private fun look(world: World, askedBy: Int, accountId: Long, masterId: Long, id: EntityId, answer: CompletableFuture<ByteArray>) {
    val isHere = world.has(id, Master::class) && !world.isGhost(id) && world.get(id, Account::class)?.accountId == accountId

    if (isHere && !world.has(id, PersistAndRemove::class)) {
      // The asker judges what the player does by its master, so it gets the copy with the answer.
      ghosts.showNow(world, askedBy, id)
      answer.complete(byteArrayOf(HELD))
      return
    }

    // On its way out: it goes now and not with the next tick, so that its last save is queued before the answer.
    if (isHere) leaving.persistAndRemove(world, listOf(id))
    // The asker reads the master from the database next, so the answer waits behind every write queued here.
    jobs.submit(masterId) { answer.complete(byteArrayOf(NOT_HERE)) }
  }

  private companion object {
    const val HELD: Byte = 1
    const val NOT_HERE: Byte = 2
  }
}
