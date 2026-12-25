package net.bestia.zone.world.stream

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.worldgen.core.ChunkPos
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.persistence.UnwrittenKeys
import net.bestia.zone.world.WorldService
import org.springframework.stereotype.Service
import net.bestia.zone.world.persistence.PersistedChunkEdit
import net.bestia.zone.world.persistence.PersistedChunkEditRepository

/** Keeps terrain edits across a restart: writes edited chunks out, and reads them back, all at boot or one area later. */
@Service
class ChunkEditJournal(
  private val chunkService: ChunkService,
  private val repository: PersistedChunkEditRepository,
  private val worldService: WorldService,
  private val asyncJobExecutor: AsyncJobExecutor,
  /** Restored and flushed with the terrain, so a crash cannot leave the tallies and the dug ground apart. */
  private val carveTally: CarveTally? = null,
) {

  private val unwritten = UnwrittenKeys<ChunkPos>()

  /**
   * Restores the saved edits into [ChunkService]. At boot, before the tick runs: a chunk edited this run
   * cannot take a saved edit any more.
   */
  fun restoreAll() {
    restore(readable(repository.findAll()))
    restoreTallies()
  }

  /** The carve tallies are not kept by area yet: every node reads all of them. */
  fun restoreTallies() {
    carveTally?.restoreAll()
  }

  /** Puts [edits] into chunks nothing has read yet. At boot, like [restoreAll]; later it is [adopt]. */
  fun restore(edits: List<ChunkService.SavedEdit>) {
    var restored = 0
    for (saved in edits) {
      // Kept, not deleted: a build that can read it again should get it back.
      runCatching { chunkService.restore(saved) }
        .onSuccess { restored++ }
        .onFailure { e -> LOG.error(e) { "Terrain edit of ${saved.chunk} cannot be restored and is skipped" } }
    }

    LOG.info { "Restored $restored edited chunks" }
  }

  /**
   * The saved edits of the chunk columns [xs] × [ys], to hand to [adopt]. Reads the database, so not on the tick.
   * The ranges are chunk coordinates inside the world; an area across the world's seam is two calls.
   */
  fun savedWithin(xs: IntRange, ys: IntRange): List<ChunkService.SavedEdit> {
    return readable(repository.findAllByIdChunkXBetweenAndIdChunkYBetween(xs.first, xs.last, ys.first, ys.last))
  }

  /**
   * Takes [edits] in while the world runs. On the tick.
   *
   * @return how many chunks changed; the rest were already at that revision
   */
  fun adopt(edits: List<ChunkService.SavedEdit>): Int {
    var adopted = 0
    for (saved in edits) {
      runCatching { chunkService.adopt(saved) }
        .onSuccess { changed -> if (changed) adopted++ }
        .onFailure { e -> LOG.error(e) { "Terrain edit of ${saved.chunk} cannot be taken in and is skipped" } }
    }

    return adopted
  }

  /** Drops the rows no build can use any more and decodes the rest. A row that does not decode is kept and skipped. */
  private fun readable(rows: List<PersistedChunkEdit>): List<ChunkService.SavedEdit> {
    val shapeVersion = worldService.record.shapeVersion
    val pipelineVersion = worldService.record.pipelineVersion
    val (current, stale) = rows.partition {
      it.worldShapeVersion == shapeVersion && it.pipelineVersion == pipelineVersion
    }

    if (stale.isNotEmpty()) {
      repository.deleteAll(stale)
      LOG.warn { "Dropped ${stale.size} terrain edits made on another world or pipeline" }
    }

    // Pre-release, so nothing converts them: a carve from before edits named their block is simply lost.
    val (legacy, usable) = current.partition { it.isLegacyDelta }
    if (legacy.isNotEmpty()) {
      repository.deleteAll(legacy)
      LOG.warn { "Dropped ${legacy.size} terrain edits stored in the old removal-only format" }
    }

    return usable.mapNotNull { row ->
      runCatching { row.toSavedEdit() }
        .onFailure { e -> LOG.error(e) { "Terrain edit ${row.id} cannot be read and is skipped" } }
        .getOrNull()
    }
  }

  /**
   * Writes every chunk edited since the last call, and the ones the database refused then. On the tick or inside a
   * lease; the write is a DB job.
   */
  fun flushDirty(): Int {
    carveTally?.flushDirty()
    chunkService.markUnsaved(unwritten.drain())
    val edits = chunkService.drainUnsaved()
    if (edits.isEmpty()) return 0

    val shapeVersion = worldService.record.shapeVersion
    val pipelineVersion = worldService.record.pipelineVersion

    for (saved in edits) {
      asyncJobExecutor.submit(saved.chunk) {
        unwritten.rememberOnFailure(listOf(saved.chunk)) {
          repository.save(PersistedChunkEdit.of(saved, shapeVersion, pipelineVersion))
        }
      }
    }

    return edits.size
  }

  private companion object {
    private val LOG = KotlinLogging.logger { }
  }
}
