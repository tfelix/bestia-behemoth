package net.bestia.zone.cluster

import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlin.test.Test
import kotlin.test.assertContentEquals
import net.bestia.zone.geometry.UndividedGround
import net.bestia.zone.geometry.UndividedGround.Ground

class MoveGroupsTest {

  private val worldCells = mockk<WorldCells> {
    every { count } returns 6
    every { touching(TOWN) } returns setOf(4, 1)
    every { touching(LAIR) } returns setOf(5, 4)
    every { touching(HAMLET) } returns setOf(2)
  }

  @Test
  fun `cells that share ground share a group, named by its lowest cell`() {
    val sut = MoveGroups(listOf(UndividedGround { listOf(TOWN) }), worldCells, mockk())

    assertContentEquals(intArrayOf(0, 1, 2, 3, 1, 5), sut.groupByCell())
  }

  @Test
  fun `ground of two sources that meets in a cell makes one group`() {
    val sut = MoveGroups(listOf(UndividedGround { listOf(TOWN, HAMLET) }, UndividedGround { listOf(LAIR) }), worldCells, mockk())

    assertContentEquals(intArrayOf(0, 1, 2, 3, 1, 1), sut.groupByCell())
  }

  @Test
  fun `a refresh writes the groups`() {
    val written = slot<IntArray>()
    val store = mockk<CellOwnerStore> { every { regroup(capture(written)) } returns 2 }

    MoveGroups(listOf(UndividedGround { listOf(TOWN) }), worldCells, store).refresh()

    assertContentEquals(intArrayOf(0, 1, 2, 3, 1, 5), written.captured)
  }

  private companion object {
    val TOWN = Ground(10.0, 10.0, radius = 1.0)
    val LAIR = Ground(20.0, 20.0, radius = 1.0)
    val HAMLET = Ground(30.0, 30.0, radius = 1.0)
  }
}
