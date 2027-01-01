package net.bestia.zone.world.mana

import net.bestia.zone.world.mana.ManaField.Cell
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ManaFieldTest {

  private val field = ManaField()

  @Test
  fun `one mote raises one cell by a thousandth`() {
    field.add(10.0, 10.0, motes = 1.0)

    assertEquals(0.001, field.deltaAt(100.0, 100.0), 1e-12)
    assertEquals(0.0, field.deltaAt(200.0, 100.0))
  }

  @Test
  fun `motes spread over a radius keep their total`() {
    field.add(1000.0, 1000.0, motes = 100.0, radius = 500.0)

    val cells = field.cellsWithin(1000.0, 1000.0, 500.0)
    val total = cells.sumOf { field.deltaOf(it.x, it.y) } / ManaField.DELTA_PER_MOTE

    assertEquals(100.0, total, 1e-9)
    assertEquals(1, field.tileCount)
  }

  @Test
  fun `cells west and south of the origin land in their own tiles`() {
    field.setDelta(Cell(-1, -1), 0.5)
    field.setDelta(Cell(0, 0), 0.25)

    assertEquals(0.5, field.deltaAt(-1.0, -1.0))
    assertEquals(0.25, field.deltaAt(1.0, 1.0))
    assertEquals(2, field.tileCount)
  }

  @Test
  fun `neighbouring cells rarely share a hash`() {
    val block = (-64 until 64).flatMap { y -> (-64 until 64).map { x -> Cell(x, y) } }

    val hashes = block.map { it.hashCode() }.toSet()

    assertTrue(hashes.size > block.size * 0.99, "${hashes.size} hashes for ${block.size} cells")
    assertEquals(Cell(-3, 7).hashCode(), Cell(-3, 7).hashCode())
  }

  @Test
  fun `changes are handed out once`() {
    field.setDelta(Cell(3, 4), 0.1)

    assertEquals(1, field.takeChanges().written.size)
    assertEquals(0, field.takeChanges().written.size)
  }

  @Test
  fun `the play of a node is handed out once, and only since it was first asked for`() {
    field.add(10.0, 10.0, motes = 5.0)
    assertTrue(field.takeOwnChanges().isEmpty())

    field.add(10.0, 10.0, motes = 2.0)
    field.setDelta(Cell(3, 3), 0.5)

    val own = field.takeOwnChanges()
    assertEquals(2 * ManaField.DELTA_PER_MOTE, own.getValue(Cell(0, 0)), 1e-12)
    assertEquals(0.5, own.getValue(Cell(3, 3)), 1e-12)
    assertTrue(field.takeOwnChanges().isEmpty())
  }

  @Test
  fun `the keeper adds the play of another node without counting it as its own`() {
    field.takeOwnChanges()

    field.addChanges(mapOf(Cell(1, 1) to 0.25))

    assertEquals(0.25, field.deltaOf(1, 1), 1e-12)
    assertTrue(field.takeOwnChanges().isEmpty())
  }

  @Test
  fun `a copy takes the keeper's tiles and drops the ones the keeper dropped`() {
    field.add(10.0, 10.0, motes = 5.0)
    val far = ManaField.tileKey(7, 7)
    field.replaceTile(far, DoubleArray(ManaField.TILE_CELLS * ManaField.TILE_CELLS) { 0.1 })

    field.keepOnly(setOf(far))

    assertEquals(0.0, field.deltaOf(0, 0), 1e-12)
    assertEquals(0.1, field.deltaOf(7 * ManaField.TILE_CELLS, 7 * ManaField.TILE_CELLS), 1e-12)
  }
}
