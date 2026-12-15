package net.bestia.zone.world.stream

import net.bestia.worldgen.core.ChunkPos

/**
 * The chunks another node simulates. That node tells an account what stands in such a chunk, so an entity, a
 * prop or an edit has one node that speaks for it.
 */
interface ForeignChunks {

  fun isForeign(chunk: ChunkPos): Boolean

  /**
   * [accountId] is to hold [chunk]: its owner sends the terrain and then what stands in it. Called again when
   * the client asks for the chunk again. On the tick.
   */
  fun watch(accountId: Long, chunk: ChunkPos)

  /** The counterpart of [watch], also when the account is gone. On the tick. */
  fun unwatch(accountId: Long, chunk: ChunkPos)

  /** [accountId] holds nothing any more; its chunks were each told to [unwatch]. On the tick. */
  fun forgot(accountId: Long)
}
