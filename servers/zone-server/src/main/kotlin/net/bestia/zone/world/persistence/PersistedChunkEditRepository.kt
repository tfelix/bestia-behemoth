package net.bestia.zone.world.persistence

import org.springframework.data.jpa.repository.JpaRepository

interface PersistedChunkEditRepository : JpaRepository<PersistedChunkEdit, PersistedChunkEdit.Key> {

  /** The edits of a block of chunk columns, bounds included. The key starts with `chunk_x`, so it is a range read. */
  fun findAllByIdChunkXBetweenAndIdChunkYBetween(minX: Int, maxX: Int, minY: Int, maxY: Int): List<PersistedChunkEdit>
}
