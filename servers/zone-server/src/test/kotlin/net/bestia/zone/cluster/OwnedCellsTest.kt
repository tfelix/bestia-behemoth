package net.bestia.zone.cluster

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.geometry.CellSet
import net.bestia.zone.geometry.Vec3L
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OwnedCellsTest {

  private val worldCells = mockk<WorldCells> {
    every { of(HERE) } returns 7
    every { of(THERE) } returns 8
  }
  private val sut = OwnedCells(worldCells)

  @Test
  fun `a node owns a place when it owns the cell of the place`() {
    val cells = CellSet.Of(setOf(7))

    assertTrue(sut.owns(HERE, cells))
    assertFalse(sut.owns(THERE, cells))
  }

  @Test
  fun `a node owns a chunk column when it owns the cell of the column`() {
    every { worldCells.ofColumn(3, 3) } returns 7
    every { worldCells.ofColumn(70, 3) } returns 8
    val cells = CellSet.Of(setOf(7))

    assertTrue(sut.ownsColumn(3, 3, cells))
    assertFalse(sut.ownsColumn(70, 3, cells))
  }

  @Test
  fun `a node that simulates nothing owns no place`() {
    val gateway = OwnedCells(worldCells, ClusterConfig(simulatesWorld = false))

    assertFalse(gateway.owns(HERE))
    assertFalse(gateway.owns(THERE))
  }

  @Test
  fun `a node owns the places of the cells it took`() {
    sut.take(setOf(7), cellCount = 9)

    assertTrue(sut.owns(HERE))
    assertFalse(sut.owns(THERE))
  }

  @Test
  fun `a node that took every cell asks for all of them at once`() {
    sut.take(setOf(7, 8), cellCount = 2)

    assertEquals(CellSet.All, sut.current())
  }

  @Test
  fun `a node that owns everything does not need the grid`() {
    assertTrue(sut.owns(HERE))

    verify(exactly = 0) { worldCells.of(any()) }
  }

  private companion object {
    val HERE = Vec3L(10, 10, 0)
    val THERE = Vec3L(5_000, 10, 0)
  }
}
