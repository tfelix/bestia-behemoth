package net.bestia.zone.world.stream

import net.bestia.worldgen.core.ChunkPos

/**
 * The chunks another node simulates. That node tells an account what stands in such a chunk, so an entity, a
 * prop or an edit has one node that speaks for it.
 */
interface ForeignChunks {

  fun isForeign(chunk: ChunkPos): Boolean

  /** [accountId] was sent the terrain of [chunk] and now needs what stands in it. On the tick. */
  fun watch(accountId: Long, chunk: ChunkPos)

  /** The counterpart of [watch], also when the account is gone. On the tick. */
  fun unwatch(accountId: Long, chunk: ChunkPos)
}
