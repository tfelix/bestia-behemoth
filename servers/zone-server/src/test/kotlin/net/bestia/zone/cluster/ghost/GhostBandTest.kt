package net.bestia.zone.cluster.ghost

import io.mockk.every
import io.mockk.mockk
import net.bestia.zone.cluster.CellGrid
import net.bestia.zone.cluster.CellTable
import net.bestia.zone.cluster.WorldCells
import net.bestia.zone.cluster.link.LinkSelf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GhostBandTest {

  /** Two cells side by side: this node owns the west one, another node the east one. */
  private val worldCells = mockk<WorldCells> {
    every { ofColumn(any(), any()) } answers { if (firstArg<Int>() < CellGrid.CELL_CHUNKS) WEST_CELL else EAST_CELL }
  }
  private val cells = mockk<CellTable> {
    every { ownerOf(WEST_CELL) } returns SELF
    every { ownerOf(EAST_CELL) } returns NEIGHBOUR
    every { owners() } returns setOf(SELF, NEIGHBOUR)
  }
  private val self = mockk<LinkSelf> { every { nodeId } returns SELF }
  private val sut = GhostBand(cells, worldCells, self)

  @Test
  fun `the last column before a border is seen by the neighbour`() {
    assertEquals(setOf(NEIGHBOUR), sut.neighboursAt(CellGrid.CELL_CHUNKS - 1, 10))
  }

  @Test
  fun `a column further in is seen by nobody else`() {
    assertEquals(emptySet(), sut.neighboursAt(CellGrid.CELL_CHUNKS - 1 - GhostBand.WIDTH_CHUNKS, 10))
    assertEquals(emptySet(), sut.neighboursAt(30, 30))
  }

  @Test
  fun `a column at an edge between two own cells is seen by nobody else`() {
    assertEquals(emptySet(), sut.neighboursAt(10, CellGrid.CELL_CHUNKS - 1))
  }

  @Test
  fun `a node that owns everything has no neighbours`() {
    every { cells.owners() } returns setOf(SELF)
    assertFalse(sut.hasNeighbours())

    every { cells.owners() } returns setOf(SELF, NEIGHBOUR)
    assertTrue(sut.hasNeighbours())
  }

  private companion object {
    const val SELF = 31
    const val NEIGHBOUR = 32
    const val WEST_CELL = 0
    const val EAST_CELL = 1
  }
}
