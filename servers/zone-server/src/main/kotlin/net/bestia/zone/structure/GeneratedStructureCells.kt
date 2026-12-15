package net.bestia.zone.structure

import net.bestia.worldgen.core.ChunkPos

/**
 * Cells the world itself built, such as the walls of a town's houses: merged with the player-built ones wherever
 * cells are read. Stated here and answered from above, because what decides them lives in higher layers.
 */
interface GeneratedStructureCells {

  /** The cells inside [chunk], in global voxel positions. Must be quick on a repeat: it is asked per chunk build. */
  fun cellsIn(chunk: ChunkPos): List<StructureCell>

  /** Tells [listener] which chunks' cells changed, so their walk tables are rebuilt. */
  fun onChanged(listener: (Collection<ChunkPos>) -> Unit)
}
