package net.bestia.zone.structure

import net.bestia.worldgen.core.ChunkPos
import net.bestia.worldgen.core.WorldConfig
import net.bestia.worldgen.derived.Edges
import net.bestia.worldgen.derived.StructureCells
import net.bestia.worldgen.voxel.Occupancy
import net.bestia.zone.world.stream.ChunkCoords

/**
 * The cells of every standing building piece, by chunk, and an immutable [StructureCells] snapshot per chunk for
 * whoever builds walk tables from them.
 *
 * Not thread safe: owned by the tick thread. A snapshot may go to any thread.
 */
class StructureCellIndex(
  private val config: WorldConfig,
  /** The world's own cells in a chunk, merged under the pieces; see [GeneratedStructureCells]. */
  private val generated: (ChunkPos) -> List<StructureCell> = { emptyList() },
  private val normalise: (ChunkPos) -> ChunkPos,
) {

  private class LocalCell(
    val chunk: ChunkPos,
    val localX: Int,
    val localY: Int,
    val localZ: Int,
    val fill: Int,
    val edges: Int,
    val frames: Int
  )

  private val cellsByPiece = HashMap<Long, List<LocalCell>>()
  private val piecesByChunk = HashMap<ChunkPos, MutableSet<Long>>()
  private val snapshots = HashMap<ChunkPos, StructureCells>()

  /**
   * Snapshots of chunks only the world built in, the most recently asked last. Bounded, unlike [snapshots]: those
   * are kept for as long as a player's pieces stand, these are rebuilt from the world on a miss.
   */
  private val generatedOnly = object : LinkedHashMap<ChunkPos, StructureCells>(MAX_GENERATED_ONLY, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<ChunkPos, StructureCells>?): Boolean {
      return size > MAX_GENERATED_ONLY
    }
  }

  val pieceCount: Int
    get() {
      return cellsByPiece.size
    }

  /**
   * Puts a piece's cells in, replacing any it had.
   *
   * @return the chunks whose cells changed
   */
  fun put(pieceId: Long, cells: List<StructureCell>): Set<ChunkPos> {
    val changed = remove(pieceId).toMutableSet()

    val local = cells.map(::localise)
    cellsByPiece[pieceId] = local
    for (cell in local) {
      piecesByChunk.getOrPut(cell.chunk) { HashSet() }.add(pieceId)
      changed.add(cell.chunk)
    }
    forget(changed)

    return changed
  }

  /** @return the chunks whose cells changed, none if the piece was not here */
  fun remove(pieceId: Long): Set<ChunkPos> {
    val cells = cellsByPiece.remove(pieceId) ?: return emptySet()

    val changed = cells.mapTo(HashSet()) { it.chunk }
    for (chunk in changed) {
      val pieces = piecesByChunk.getValue(chunk)
      pieces.remove(pieceId)
      if (pieces.isEmpty()) piecesByChunk.remove(chunk)
      forget(listOf(chunk))
    }

    return changed
  }

  /** The built cells of a chunk, or null where nobody and nothing built. */
  fun cellsOf(chunk: ChunkPos): StructureCells? {
    snapshots[chunk]?.let { return it }
    generatedOnly[chunk]?.let { return it }

    val pieces = piecesByChunk[chunk]
    val world = generated(chunk)
    if (pieces == null && world.isEmpty()) return null

    val builder = StructureCells.Builder(config.chunkSize)
    for (cell in world) {
      val local = localise(cell)
      if (local.chunk == chunk) builder.add(local.localX, local.localY, local.localZ, local.fill, local.edges)
    }
    pieces?.forEach { pieceId ->
      for (cell in cellsByPiece.getValue(pieceId)) {
        if (cell.chunk == chunk) builder.add(cell.localX, cell.localY, cell.localZ, cell.fill, cell.edges)
      }
    }

    val built = builder.build()
    if (pieces == null) generatedOnly[chunk] = built else snapshots[chunk] = built

    return built
  }

  /** Drops what is remembered of [chunks], because the world's own cells in them changed. */
  fun forget(chunks: Collection<ChunkPos>) {
    for (chunk in chunks) {
      snapshots.remove(chunk)
      generatedOnly.remove(chunk)
    }
  }

  /** Whether a piece fills any of the voxel at [x], [y], [z]. */
  fun isFilled(x: Long, y: Long, z: Long): Boolean {
    val at = ChunkCoords.localise(config, x, y, z) ?: return false
    val standing = cellsOf(normalise(at.chunk)) ?: return false

    return standing.fillAt(at.localX, at.localY, at.localZ) != Occupancy.EMPTY
  }

  /** Whether any of [cells] fills a cell another piece fills, or has a wall or frame where one already stands. */
  fun isTaken(cells: List<StructureCell>): Boolean {
    val placed = cells.map(::localise)
    val framesByChunk = placed.mapTo(HashSet()) { it.chunk }.associateWith(::framesIn)

    return placed.any { cell ->
      val standing = cellsOf(cell.chunk) ?: return@any false

      val bothFilled = cell.fill != Occupancy.EMPTY &&
          standing.fillAt(cell.localX, cell.localY, cell.localZ) != Occupancy.EMPTY
      val standingFrames = framesByChunk.getValue(cell.chunk)[positionOf(cell)] ?: Edges.NONE
      val standingEdges = standing.edgesAt(cell.localX, cell.localY, cell.localZ) or standingFrames

      bothFilled || standingEdges and (cell.edges or cell.frames) != Edges.NONE
    }
  }

  /** The door frames in a chunk by position. Only placing a piece asks, so the walk snapshots do not carry them. */
  private fun framesIn(chunk: ChunkPos): Map<Triple<Int, Int, Int>, Int> {
    val built = piecesByChunk[chunk].orEmpty().flatMap(cellsByPiece::getValue)
    val frames = HashMap<Triple<Int, Int, Int>, Int>()
    for (cell in generated(chunk).map(::localise) + built) {
      if (cell.chunk == chunk && cell.frames != Edges.NONE) frames.merge(positionOf(cell), cell.frames, Int::or)
    }

    return frames
  }

  private fun positionOf(cell: LocalCell): Triple<Int, Int, Int> {
    return Triple(cell.localX, cell.localY, cell.localZ)
  }

  private fun localise(cell: StructureCell): LocalCell {
    val at = requireNotNull(ChunkCoords.localise(config, cell.x, cell.y, cell.z)) { "$cell is outside the world" }

    return LocalCell(normalise(at.chunk), at.localX, at.localY, at.localZ, cell.fill, cell.edges, cell.frames)
  }

  private companion object {
    /** About a city's worth of chunks with buildings in them. */
    const val MAX_GENERATED_ONLY = 4096
  }
}
