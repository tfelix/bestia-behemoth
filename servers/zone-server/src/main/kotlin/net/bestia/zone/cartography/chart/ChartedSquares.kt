package net.bestia.zone.cartography.chart

import net.bestia.worldgen.core.WorldWrap
import net.bestia.worldgen.core.WorldWrap.Vec2
import net.bestia.zone.cartography.coverage.Coverage
import kotlin.math.ceil

/**
 * Charted ground by squares of [squareMetres]. A full chart has millions of survey cells but only thousands of
 * squares, so the cells are read once and everything else is asked of the squares.
 */
class ChartedSquares(
  private val coverage: Coverage,
  private val wrap: WorldWrap,
  private val squareMetres: Double,
) {

  /** The charted cells of one square. Never empty, and never across the world's seam. */
  class Square(val column: Int, val row: Int) {
    var cells = 0
      private set
    private var sumX = 0.0
    private var sumY = 0.0

    val middle: Vec2
      get() {
        return Vec2(sumX / cells, sumY / cells)
      }

    internal fun add(x: Double, y: Double) {
      cells++
      sumX += x
      sumY += y
    }
  }

  private val across = ceil(wrap.width / squareMetres).toInt()
  private val down = ceil(wrap.height / squareMetres).toInt()

  val all: List<Square> = run {
    val squares = arrayOfNulls<Square>(across * down)
    coverage.forEachCell { x, y ->
      val index = rowOf(y) * across + columnOf(x)
      val square = squares[index] ?: Square(columnOf(x), rowOf(y)).also { squares[index] = it }
      square.add(x, y)
    }
    squares.filterNotNull()
  }

  /**
   * A charted spot deep inside [part]: of its squares furthest from the edge, the one nearest the average of it all.
   * The average alone is no answer, for that of a bent sea is on the land it bends around.
   */
  fun innermostSpot(part: List<Square>): Vec2 {
    val average = averageOf(part)
    return spotIn(coreOf(part).minBy { distance(average, it.middle) })
  }

  /** The last squares left when [part] is peeled from its edge inwards, one layer at a time. */
  private fun coreOf(part: List<Square>): List<Square> {
    var layer = part
    while (true) {
      val places = layer.mapTo(HashSet()) { it.column to it.row }
      val inner = layer.filter { square -> neighboursOf(square).all { it in places } }
      // The second is a part without an edge, in a world that wraps both ways.
      if (inner.isEmpty() || inner.size == layer.size) return layer

      layer = inner
    }
  }

  private fun neighboursOf(square: Square): List<Pair<Int, Int>> {
    return listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1).map { (east, north) ->
      val column = square.column + east
      val row = square.row + north
      val wrappedColumn = if (wrap.wrapsX) Math.floorMod(column, across) else column
      val wrappedRow = if (wrap.wrapsY) Math.floorMod(row, down) else row
      wrappedColumn to wrappedRow
    }
  }

  /** Averaged as offsets from the first square, so that a part on both sides of the seam does not average between them. */
  private fun averageOf(part: List<Square>): Vec2 {
    val first = part.first().middle
    val cells = part.sumOf { it.cells }
    val offsetX = part.sumOf { it.cells * wrap.deltaX(first.x, it.middle.x) } / cells
    val offsetY = part.sumOf { it.cells * wrap.deltaY(first.y, it.middle.y) } / cells

    return Vec2(first.x + offsetX, first.y + offsetY)
  }

  /** The middle of [square]'s charted cells, or the one nearest to it where the middle is a gap in the chart. */
  private fun spotIn(square: Square): Vec2 {
    val middle = square.middle
    if (coverage.contains(middle.x, middle.y)) return middle

    val grid = coverage.grid
    val west = square.column * squareMetres
    val south = square.row * squareMetres
    val columns = grid.rawCellXOf(west)..grid.rawCellXOf(west + squareMetres)
    val rows = grid.rawCellYOf(south)..grid.rawCellYOf(south + squareMetres)

    return rows
      .flatMap { row -> columns.map { Vec2(grid.cellCentreX(it), grid.cellCentreY(row)) } }
      .filter { columnOf(it.x) == square.column && rowOf(it.y) == square.row && coverage.contains(it.x, it.y) }
      .minBy { distance(middle, it) }
  }

  private fun distance(from: Vec2, to: Vec2): Double {
    return wrap.distance(from.x, from.y, to.x, to.y)
  }

  /** The last survey cell can stick out of the world a little, centre included. */
  private fun columnOf(x: Double): Int {
    return (x / squareMetres).toInt().coerceAtMost(across - 1)
  }

  private fun rowOf(y: Double): Int {
    return (y / squareMetres).toInt().coerceAtMost(down - 1)
  }
}
