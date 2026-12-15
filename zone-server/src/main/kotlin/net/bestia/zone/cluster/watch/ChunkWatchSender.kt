package net.bestia.zone.cluster.watch

import net.bestia.worldgen.core.ChunkPos
import net.bestia.zone.cluster.CellTable
import net.bestia.zone.cluster.WorldCells
import net.bestia.zone.cluster.link.LinkSelf
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.cluster.link.NodeLink
import net.bestia.zone.world.stream.ChunkSubscriptionService
import net.bestia.zone.world.stream.ForeignChunks
import org.springframework.stereotype.Component

/** The viewer's side: reports the chunks of other nodes that this node's players hold to their owners. */
@Component
class ChunkWatchSender(
  private val cells: CellTable,
  private val worldCells: WorldCells,
  private val self: LinkSelf,
  private val link: NodeLink,
  private val subscriptions: ChunkSubscriptionService,
  private val shown: ShownEntities,
) : ForeignChunks {

  /** Owners that missed a message or were away. What they know of this node's watches may be wrong. */
  private val behind = HashSet<Int>()

  init {
    subscriptions.leaveForeignChunksTo(this)
  }

  override fun isForeign(chunk: ChunkPos): Boolean {
    val owner = ownerOf(chunk)

    // A chunk without an owner stays with this node, so a viewer is at least told what this node knows.
    return owner != null && owner != self.nodeId
  }

  override fun watch(accountId: Long, chunk: ChunkPos) {
    tellOwner(ChunkWatch(accountId, chunk, holds = true))
  }

  override fun unwatch(accountId: Long, chunk: ChunkPos) {
    tellOwner(ChunkWatch(accountId, chunk, holds = false))
  }

  override fun forgot(accountId: Long) {
    shown.forget(accountId)
  }

  private fun tellOwner(watch: ChunkWatch) {
    val owner = ownerOf(watch.chunk) ?: return

    if (!link.send(owner, LinkTopic.CHUNK_WATCH, watch.encode())) behind += owner
  }

  fun ownerIsBehind(nodeId: Int) {
    behind += nodeId
  }

  /** Tells every owner that is behind all watches anew. One that cannot be reached stays behind. On the tick. */
  fun tellAgain() {
    if (behind.isEmpty()) return

    behind.removeIf { owner -> startOverWith(owner) }
  }

  private fun startOverWith(owner: Int): Boolean {
    if (!link.send(owner, LinkTopic.CHUNK_WATCH_START_OVER, EMPTY)) return false

    for ((accountId, chunks) in subscriptions.watchedElsewhere()) {
      for (chunk in chunks) {
        if (ownerOf(chunk) != owner) continue
        if (!link.send(owner, LinkTopic.CHUNK_WATCH, ChunkWatch(accountId, chunk, holds = true).encode())) return false
      }
    }

    return true
  }

  private fun ownerOf(chunk: ChunkPos): Int? {
    return cells.ownerOf(worldCells.ofColumn(chunk.x, chunk.y))
  }

  private companion object {
    val EMPTY = ByteArray(0)
  }
}
