package net.bestia.zone.world.mana

import io.mockk.every
import io.mockk.mockk
import net.bestia.zone.world.mana.ManaField.Cell
import net.bestia.zone.world.time.BestiaClock
import org.junit.jupiter.api.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ManaFieldPassTest {

  private val field = ManaField()
  private val ground = object : ManaFieldRule.Ground {
    override fun startDensity(cell: Cell): Double {
      return 0.1
    }

    override fun isSanctuary(cell: Cell): Boolean {
      return false
    }
  }
  private val clock = mockk<BestiaClock> { every { speedFactor } returns 3.0 }

  /** Runs in the middle of a pass, on the copy, like a cast that lands while the pass is under way. */
  private var meanwhile: () -> Unit = {}
  private val wounds = mockk<WoundSources> { every { pour(any(), any()) } answers { meanwhile() } }

  private val sut = ManaFieldPass(field, ground, wounds, ManaTiers(field, ground), ManaFieldConfig(), clock)

  @Test
  fun `a pass changes the field as the rule alone would`() {
    val expected = ManaField()
    listOf(field, expected).forEach { it.addToCell(AT_THE_EDGE, motes = 500.0) }
    ManaFieldRule(ManaFieldConfig(), SECONDS_PER_DAY / 3.0).step(expected, ground, MINUTE)

    sut.run(MINUTE)

    assertEquals(expected.tileKeys().toSet(), field.tileKeys().toSet())
    expected.tileKeys().forEach { assertContentEquals(expected.copyOfTile(it), field.copyOfTile(it)) }
  }

  @Test
  fun `mana that play adds during a pass is not lost`() {
    field.addToCell(CELL, motes = 500.0)
    meanwhile = {
      field.addToCell(CELL, motes = 100.0)
      field.addToCell(FAR, motes = 100.0)
    }

    sut.run(MINUTE)

    assertEquals(600.0 * ManaField.DELTA_PER_MOTE, field.deltaOf(CELL.x, CELL.y), absoluteTolerance = 0.001)
    assertEquals(100.0 * ManaField.DELTA_PER_MOTE, field.deltaOf(FAR.x, FAR.y))
  }

  @Test
  fun `a tile that fades out goes, unless play used it again meanwhile`() {
    field.addToCell(CELL, motes = 0.0001)
    field.addToCell(FAR, motes = 0.0001)
    meanwhile = { field.addToCell(FAR, motes = 100.0) }

    sut.run(MINUTE)

    assertEquals(listOf(ManaField.tileKeyOf(FAR.x, FAR.y)), field.tileKeys())
    val changes = field.takeChanges()
    assertEquals(setOf(ManaField.tileKeyOf(CELL.x, CELL.y)), changes.dropped)
    assertTrue(ManaField.tileKeyOf(FAR.x, FAR.y) in changes.written)
  }

  @Test
  fun `a field cleared during a pass stays empty`() {
    field.addToCell(CELL, motes = 500.0)
    meanwhile = { field.clear() }

    sut.run(MINUTE)

    assertEquals(0, field.tileCount)
  }

  private companion object {
    const val MINUTE = 60.0
    const val SECONDS_PER_DAY = 86_400.0
    val CELL = Cell(10, 10)
    val AT_THE_EDGE = Cell(0, 10)
    val FAR = Cell(500, 500)
  }
}
