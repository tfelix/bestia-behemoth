package net.bestia.zone.cartography.render.trail

/**
 * Marching squares over a row-major grid, chained into polylines.
 *
 * Chained rather than left as loose segments because a contour carries a label along its length, and a
 * forest edge is stroked as one path so its antialiasing does not double up at every cell corner.
 */
internal object Isolines {

  /** A line in grid coordinates: x is the column, y the row, both at sample centres. */
  class Line(val xs: DoubleArray, val ys: DoubleArray, val closed: Boolean) {
    val size: Int get() = xs.size
  }

  fun trace(values: FloatArray, width: Int, height: Int, level: Double): List<Line> {
    val links = HashMap<Int, IntArray>()
    val points = HashMap<Int, DoubleArray>()

    fun edgePoint(edge: Int): DoubleArray {
      return points.getOrPut(edge) { crossing(values, width, edge, level) }
    }

    fun link(a: Int, b: Int) {
      edgePoint(a)
      edgePoint(b)
      attach(links, a, b)
      attach(links, b, a)
    }

    for (j in 0 until height - 1) {
      for (i in 0 until width - 1) {
        val topLeft = values[j * width + i] >= level
        val topRight = values[j * width + i + 1] >= level
        val bottomRight = values[(j + 1) * width + i + 1] >= level
        val bottomLeft = values[(j + 1) * width + i] >= level

        val top = horizontalEdge(width, i, j)
        val right = verticalEdge(width, i + 1, j)
        val bottom = horizontalEdge(width, i, j + 1)
        val left = verticalEdge(width, i, j)

        val crossed = ArrayList<Int>(4)
        if (topLeft != topRight) crossed.add(top)
        if (topRight != bottomRight) crossed.add(right)
        if (bottomRight != bottomLeft) crossed.add(bottom)
        if (bottomLeft != topLeft) crossed.add(left)

        when (crossed.size) {
          2 -> link(crossed[0], crossed[1])
          4 -> {
            // A saddle: the cell centre decides which pair of opposite corners is joined.
            val centre = (values[j * width + i] + values[j * width + i + 1] +
              values[(j + 1) * width + i + 1] + values[(j + 1) * width + i]) / 4.0
            val centreAbove = centre >= level
            if (centreAbove == topLeft) {
              link(top, right)
              link(bottom, left)
            } else {
              link(left, top)
              link(right, bottom)
            }
          }
        }
      }
    }

    return chain(links, points)
  }

  private fun attach(links: HashMap<Int, IntArray>, from: Int, to: Int) {
    val slots = links.getOrPut(from) { intArrayOf(-1, -1) }
    if (slots[0] == -1) slots[0] = to else slots[1] = to
  }

  private fun horizontalEdge(width: Int, i: Int, j: Int): Int {
    return (j * width + i) * 2
  }

  private fun verticalEdge(width: Int, i: Int, j: Int): Int {
    return (j * width + i) * 2 + 1
  }

  private fun crossing(values: FloatArray, width: Int, edge: Int, level: Double): DoubleArray {
    val cell = edge / 2
    val i = cell % width
    val j = cell / width
    val vertical = edge % 2 == 1

    val a = values[cell].toDouble()
    val b = if (vertical) values[cell + width].toDouble() else values[cell + 1].toDouble()
    val t = ((level - a) / (b - a)).coerceIn(0.0, 1.0)

    return if (vertical) doubleArrayOf(i.toDouble(), j + t) else doubleArrayOf(i + t, j.toDouble())
  }

  private fun chain(links: HashMap<Int, IntArray>, points: HashMap<Int, DoubleArray>): List<Line> {
    val visited = HashSet<Int>()
    val lines = ArrayList<Line>()

    // Open lines first, starting at an end, so no open line is walked from its middle.
    for ((edge, slots) in links) {
      if (slots[1] == -1 && edge !in visited) lines.add(walk(edge, links, points, visited, closed = false))
    }
    for (edge in links.keys) {
      if (edge !in visited) lines.add(walk(edge, links, points, visited, closed = true))
    }

    return lines
  }

  private fun walk(
    start: Int,
    links: HashMap<Int, IntArray>,
    points: HashMap<Int, DoubleArray>,
    visited: HashSet<Int>,
    closed: Boolean
  ): Line {
    val xs = ArrayList<Double>()
    val ys = ArrayList<Double>()
    var previous = -1
    var current = start

    while (current != -1 && visited.add(current)) {
      val p = points.getValue(current)
      xs.add(p[0])
      ys.add(p[1])

      val slots = links.getValue(current)
      val next = if (slots[0] != previous) slots[0] else slots[1]
      previous = current
      current = next
    }

    return Line(xs.toDoubleArray(), ys.toDoubleArray(), closed)
  }
}
