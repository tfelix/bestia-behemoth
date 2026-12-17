package net.bestia.worldgen.civ

import net.bestia.worldgen.vector.Polyline
import net.bestia.worldgen.vector.Vec2d
import kotlin.math.ceil
import kotlin.math.floor

/**
 * One block of a settlement's fields: a square of the world's grid, [SIDE] metres across.
 *
 * On the grid, so every field is a rectangle of whole blocks and a player's own plot lines up with it. The
 * same grid for every settlement, so where the fields of two villages meet they fit.
 */
internal class FieldBlock(private val column: Int, private val row: Int) {

  val centre: Vec2d = Vec2d((column + 0.5) * SIDE, (row + 0.5) * SIDE)

  /** Its place on the grid as one number: the same for whichever settlement asks. */
  val key: Long = column.toLong() * 7_919L + row.toLong() * 104_729L

  /**
   * The block cut into its strips, each a rectangle, counter-clockwise.
   *
   * Two to four of them, all the same way: a block was one holding and was shared out in strips side by side.
   * Half a track is left at the block's edge and half a hedge between two strips.
   */
  fun strips(roll: (Long, Long) -> Double): List<List<Vec2d>> {
    val count = 2 + (roll(key, COUNT_SALT) * 3.0).toInt().coerceAtMost(2)
    val northSouth = roll(key, WAY_SALT) < 0.5
    val low = TRACK * 0.5
    val high = SIDE - TRACK * 0.5

    return (0 until count).map { strip ->
      // Whole metres, so a strip's long sides fall on the block grid.
      val from = Math.round(low + (high - low) * strip / count) + HEDGE * 0.5
      val to = Math.round(low + (high - low) * (strip + 1) / count) - HEDGE * 0.5
      if (northSouth) rectangle(from, low, to, high) else rectangle(low, from, high, to)
    }
  }

  private fun rectangle(fromX: Double, fromY: Double, toX: Double, toY: Double): List<Vec2d> {
    val x = column * SIDE
    val y = row * SIDE
    return listOf(Vec2d(x + fromX, y + fromY), Vec2d(x + toX, y + fromY), Vec2d(x + toX, y + toY), Vec2d(x + fromX, y + toY))
  }

  companion object {

    /** Every block whose middle lies within [reach] of [centre]. */
    fun around(centre: Vec2d, reach: Double): List<FieldBlock> {
      val out = ArrayList<FieldBlock>()
      for (row in floor((centre.y - reach) / SIDE).toInt()..ceil((centre.y + reach) / SIDE).toInt()) {
        for (column in floor((centre.x - reach) / SIDE).toInt()..ceil((centre.x + reach) / SIDE).toInt()) {
          val block = FieldBlock(column, row)
          if (block.centre.distanceTo(centre) <= reach) out.add(block)
        }
      }
      return out
    }

    /**
     * The tracks between [blocks]: each grid line that has a worked block on both sides, in runs as long as
     * the blocks along it.
     *
     * Not round the outside too. A track is worn by those who work the ground either side of it, and one that
     * frames the last field leads nowhere. And on every second line only: between them two blocks meet at a
     * hedge, as two holdings do that are both reached from their far side.
     */
    fun tracksBetween(blocks: List<FieldBlock>): List<Polyline> {
      val worked = blocks.map { it.column to it.row }.toSet()
      // A track is named by the grid line it lies on and how far along it starts.
      val eastWest = worked
        .filter { (column, row) -> row % 2 == 0 && (column to row - 1) in worked }
        .map { (column, row) -> row to column }
        .toSet()
      val northSouth = worked
        .filter { (column, row) -> column % 2 == 0 && (column - 1 to row) in worked }
        .map { (column, row) -> column to row }
        .toSet()

      return runs(eastWest).map { (line, from, to) -> Polyline(listOf(Vec2d(from * SIDE, line * SIDE), Vec2d(to * SIDE, line * SIDE))) } +
        runs(northSouth).map { (line, from, to) -> Polyline(listOf(Vec2d(line * SIDE, from * SIDE), Vec2d(line * SIDE, to * SIDE))) }
    }

    /** Pieces of grid line joined end to end: the line, where a run starts and where it ends. */
    private fun runs(pieces: Set<Pair<Int, Int>>): List<Triple<Int, Int, Int>> {
      val out = ArrayList<Triple<Int, Int, Int>>()
      for ((line, along) in pieces.groupBy({ it.first }, { it.second }).toSortedMap()) {
        var from = Int.MIN_VALUE
        var last = Int.MIN_VALUE
        for (at in along.sorted()) {
          if (from != Int.MIN_VALUE && at != last + 1) {
            out.add(Triple(line, from, last + 1))
            from = Int.MIN_VALUE
          }
          if (from == Int.MIN_VALUE) from = at
          last = at
        }
        if (from != Int.MIN_VALUE) out.add(Triple(line, from, last + 1))
      }
      return out
    }

    /** Metres along a block's side: room for three strips a team can plough in a day. */
    private const val SIDE = 96.0

    /** Metres between the fields of two blocks: the track and its verges. */
    private const val TRACK = 8.0

    /** Metres between two strips of one block. */
    private const val HEDGE = 2.0

    private const val COUNT_SALT = 0x73L
    private const val WAY_SALT = 0x74L
  }
}
