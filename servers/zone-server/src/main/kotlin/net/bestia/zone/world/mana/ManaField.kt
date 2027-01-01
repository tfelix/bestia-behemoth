package net.bestia.zone.world.mana

import net.bestia.zone.util.mixedHash
import org.springframework.stereotype.Component
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max

/**
 * The mana play has added to the world or taken from it, on top of the start density.
 *
 * Only the difference is kept, on 128 m cells grouped into 4 km tiles. A tile exists only where something
 * happened, so an untouched world holds no tiles at all.
 *
 * Guarded by its own monitor. Casts, kills, fire and decay release mana from systems that run in parallel within
 * one tick wave, so every method locks the field, and a caller that walks the tiles works on copies of them.
 */
@Component
class ManaField {

  private val tiles = HashMap<Long, DoubleArray>()

  /** Tiles changed since the last [takeChanges], and tiles dropped since then. */
  private val changed = HashSet<Long>()
  private val dropped = HashSet<Long>()

  /** What play on this node changed since the last [takeOwnChanges]. Null on a node nobody asks. */
  private var ownChanges: HashMap<Cell, Double>? = null

  val tileCount: Int
    @Synchronized get() = tiles.size

  @Synchronized
  fun deltaAt(x: Double, y: Double): Double = deltaOf(cellOf(x), cellOf(y))

  @Synchronized
  fun deltaOf(cellX: Int, cellY: Int): Double {
    val tile = tiles[tileKeyOf(cellX, cellY)] ?: return 0.0
    return tile[indexOf(cellX, cellY)]
  }

  /** Spreads [motes] evenly over the cells whose centre lies within [radius] metres, at least the one under it. */
  @Synchronized
  fun add(x: Double, y: Double, motes: Double, radius: Double = 0.0) {
    val cells = cellsWithin(x, y, radius)
    val perCell = motes * DELTA_PER_MOTE / cells.size
    cells.forEach { addTo(it, perCell) }
  }

  @Synchronized
  fun addToCell(cell: Cell, motes: Double) {
    addTo(cell, motes * DELTA_PER_MOTE)
  }

  @Synchronized
  fun setDelta(cell: Cell, delta: Double) {
    val tile = tileOf(cell.x, cell.y)
    val index = indexOf(cell.x, cell.y)
    ownChanges?.merge(cell, delta - tile[index], Double::plus)
    tile[index] = delta
    changed += tileKeyOf(cell.x, cell.y)
  }

  /** What play on this node added or took since the last call, as change per cell. For the node that keeps the field. */
  @Synchronized
  fun takeOwnChanges(): Map<Cell, Double> {
    val taken = ownChanges.orEmpty()
    ownChanges = HashMap()
    return taken
  }

  /** The play of another node, on the node that keeps the field. */
  @Synchronized
  fun addChanges(ofAnotherNode: Map<Cell, Double>) {
    ofAnotherNode.forEach { (cell, delta) ->
      tileOf(cell.x, cell.y)[indexOf(cell.x, cell.y)] += delta
      changed += tileKeyOf(cell.x, cell.y)
    }
  }

  /** A tile as the keeping node has it, on a node that holds a copy. */
  @Synchronized
  fun replaceTile(key: Long, delta: DoubleArray) {
    restore(key, delta)
    changed += key
  }

  /** Drops every tile the keeping node no longer has. */
  @Synchronized
  fun keepOnly(keys: Set<Long>) {
    tiles.keys.filter { it !in keys }.forEach(::drop)
  }

  @Synchronized
  fun cellsWithin(x: Double, y: Double, radius: Double): List<Cell> {
    val centre = Cell(cellOf(x), cellOf(y))
    val reach = (radius / CELL_METRES).toInt() + 1
    val inside = ArrayList<Cell>()

    for (cy in centre.y - reach..centre.y + reach) {
      for (cx in centre.x - reach..centre.x + reach) {
        val dx = (cx + 0.5) * CELL_METRES - x
        val dy = (cy + 0.5) * CELL_METRES - y
        if (dx * dx + dy * dy <= radius * radius) inside += Cell(cx, cy)
      }
    }

    return inside.ifEmpty { listOf(centre) }
  }

  /** Every cell holding a delta, for the field rule to walk. */
  @Synchronized
  internal fun tileKeys(): List<Long> = tiles.keys.toList()

  @Synchronized
  internal fun tileArray(key: Long): DoubleArray? = tiles[key]

  @Synchronized
  internal fun ensureTile(key: Long): DoubleArray = tiles.getOrPut(key) { DoubleArray(TILE_CELLS * TILE_CELLS) }

  @Synchronized
  internal fun markChanged(key: Long) {
    changed += key
  }

  @Synchronized
  internal fun drop(key: Long) {
    if (tiles.remove(key) == null) return
    changed -= key
    dropped += key
  }

  /** Hands the tiles to write and to delete since the last call, and forgets them. */
  @Synchronized
  fun takeChanges(): Changes {
    val written = changed.mapNotNull { key -> tiles[key]?.let { key to it.copyOf() } }.toMap()
    val gone = dropped.toSet()
    changed.clear()
    dropped.clear()

    return Changes(written, gone)
  }

  /** One tile as it is now, so a reader that goes over it does not hold up the game. */
  @Synchronized
  internal fun copyOfTile(key: Long): DoubleArray? {
    return tiles[key]?.copyOf()
  }

  /** Locked tile by tile, not as a whole: [applyStep] counts each tile's change from its own copy. */
  internal fun copyOfTiles(): Map<Long, DoubleArray> {
    return tileKeys().mapNotNull { key -> copyOfTile(key)?.let { key to it } }.toMap()
  }

  /**
   * Takes over what the field rule did to [stepped], which started out as [before]. What play added since then
   * stays on top of it. Locked tile by tile, so play never waits for the whole field.
   */
  internal fun applyStep(before: Map<Long, DoubleArray>, stepped: ManaField) {
    (before.keys + stepped.tileKeys()).forEach { key -> applyStep(key, before[key], stepped.tileArray(key)) }
  }

  /** [after] is null for a tile that faded out. */
  @Synchronized
  private fun applyStep(key: Long, before: DoubleArray?, after: DoubleArray?) {
    // Cleared in the meantime: there is nothing left that the step could change.
    if (before != null && key !in tiles) return

    val tile = ensureTile(key)
    for (i in tile.indices) {
      val was = before?.get(i) ?: 0.0
      val now = after?.get(i) ?: 0.0
      tile[i] = if (tile[i] == was) now else tile[i] + (now - was)
    }

    if (after == null && peakOf(tile) < ManaFieldRule.FADED) drop(key) else changed += key
  }

  /** Puts a saved tile back. Boot only. */
  @Synchronized
  fun restore(key: Long, delta: DoubleArray) {
    require(delta.size == TILE_CELLS * TILE_CELLS) { "A mana tile holds ${TILE_CELLS * TILE_CELLS} cells" }
    tiles[key] = delta
  }

  @Synchronized
  fun clear() {
    tiles.clear()
    changed.clear()
    dropped.clear()
  }

  /** The largest change on a tile, so the field rule can drop tiles that have faded out. */
  @Synchronized
  internal fun peakOf(tile: DoubleArray): Double = tile.fold(0.0) { peak, delta -> max(peak, abs(delta)) }

  @Synchronized
  private fun addTo(cell: Cell, delta: Double) {
    tileOf(cell.x, cell.y)[indexOf(cell.x, cell.y)] += delta
    changed += tileKeyOf(cell.x, cell.y)
    ownChanges?.merge(cell, delta, Double::plus)
  }

  private fun tileOf(cellX: Int, cellY: Int): DoubleArray = ensureTile(tileKeyOf(cellX, cellY))

  data class Cell(val x: Int, val y: Int) {
    /** `(x shl 32) or y`, for whatever is stored per cell. */
    val key: Long get() = (x.toLong() shl 32) or (y.toLong() and 0xFFFFFFFFL)

    val centreX: Double get() = (x + 0.5) * CELL_METRES
    val centreY: Double get() = (y + 0.5) * CELL_METRES

    /** Mixed, because a block of neighbouring cells shares few values of the generated hash. */
    override fun hashCode(): Int {
      return mixedHash(key)
    }
  }

  class Changes(val written: Map<Long, DoubleArray>, val dropped: Set<Long>)

  companion object {
    const val CELL_METRES = 128.0
    const val TILE_CELLS = 32

    /** One mote is a thousandth of density on one cell, the unit every source counts in. */
    const val DELTA_PER_MOTE = 0.001

    fun cellOf(metres: Double): Int = floor(metres / CELL_METRES).toInt()

    fun tileKeyOf(cellX: Int, cellY: Int): Long =
      tileKey(Math.floorDiv(cellX, TILE_CELLS), Math.floorDiv(cellY, TILE_CELLS))

    fun tileKey(tileX: Int, tileY: Int): Long = (tileX.toLong() shl 32) or (tileY.toLong() and 0xFFFFFFFFL)

    fun tileXOf(key: Long): Int = (key shr 32).toInt()

    fun tileYOf(key: Long): Int = key.toInt()

    fun indexOf(cellX: Int, cellY: Int): Int =
      Math.floorMod(cellY, TILE_CELLS) * TILE_CELLS + Math.floorMod(cellX, TILE_CELLS)
  }
}
