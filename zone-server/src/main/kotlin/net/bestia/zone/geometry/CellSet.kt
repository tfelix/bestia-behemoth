package net.bestia.zone.geometry

/** Which of the world's ground cells something is asked for: all of them, or the ones a cluster node owns. */
sealed interface CellSet {

  operator fun contains(cell: Int): Boolean

  data object All : CellSet {
    override fun contains(cell: Int): Boolean {
      return true
    }
  }

  data class Of(val cells: Set<Int>) : CellSet {
    override fun contains(cell: Int): Boolean {
      return cell in cells
    }
  }
}
