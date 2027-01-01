package net.bestia.worldgen.core

/**
 * Remembers the columns [source] sampled last, because the slabs, the voxels and the props of one chunk column each
 * ask for its heights.
 *
 * What it answers may have a wider halo than the caller asked for: every column is sampled with the halo the voxels
 * need, so that one sampling serves all three. Safe to share across threads.
 */
class RecentColumnHeights(
  private val source: ChunkColumnSource,
  private val capacity: Int = DEFAULT_CAPACITY
) : ChunkColumnSource {

  private val recent = object : LinkedHashMap<Pair<Int, Int>, ColumnHeights>(16, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Pair<Int, Int>, ColumnHeights>): Boolean {
      return size > capacity
    }
  }

  override fun heights(chunk: ChunkPos, halo: Int): ColumnHeights {
    if (halo > SHARED_HALO) return source.heights(chunk, halo)

    val key = chunk.x to chunk.y
    synchronized(recent) { recent[key] }?.let { return it }

    // Sampled outside the lock: two threads that want the same column at once get equal heights, one of them for nothing.
    val sampled = source.heights(ChunkPos(chunk.x, chunk.y), SHARED_HALO)
    synchronized(recent) { recent[key] = sampled }
    return sampled
  }

  private companion object {
    /** What `ChunkMaterializer` needs to take a gradient at the edge of a chunk. */
    const val SHARED_HALO = 1

    /** Several views of a player, at 9 KB a column. */
    const val DEFAULT_CAPACITY = 1024
  }
}
