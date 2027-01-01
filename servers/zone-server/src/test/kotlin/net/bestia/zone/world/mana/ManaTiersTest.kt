package net.bestia.zone.world.mana

import net.bestia.zone.world.mana.ManaField.Cell
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ManaTiersTest {

  private val field = ManaField()
  private val ground = object : ManaFieldRule.Ground {
    override fun startDensity(cell: Cell) = START
    override fun isSanctuary(cell: Cell) = false
  }
  private val tiers = ManaTiers(field, ground)
  private val rule = ManaTierRule(dwellSeconds = DWELL)
  private val heard = ArrayList<ManaTiers.Change>()

  private fun update(seconds: Double) {
    heard += tiers.update(rule, seconds)
  }

  @Test
  fun `a density is cut into the tiers of the ladder`() {
    assertEquals(ManaTier.CALM, ManaTier.of(0.13))
    assertEquals(ManaTier.UNEASY, ManaTier.of(0.45))
    assertEquals(ManaTier.STORMS, ManaTier.of(0.64))
    assertEquals(ManaTier.BURN, ManaTier.of(2.0))
  }

  @Test
  fun `a place rises only after it stayed past the border for the dwell time`() {
    update(60.0)
    densityTo(0.50)

    update(60.0)
    update(DWELL - 120.0)
    assertEquals(ManaTier.CALM, tiers.tierOf(CELL))

    update(120.0)
    assertEquals(ManaTier.UNEASY, tiers.tierOf(CELL))
    assertEquals(listOf(ManaTiers.Change(CELL, ManaTier.CALM, ManaTier.UNEASY)), heard)
  }

  @Test
  fun `a place falls only once it is well below the border`() {
    update(60.0)
    densityTo(0.50)
    update(60.0)
    update(DWELL)

    densityTo(0.43)
    update(DWELL * 2)
    assertEquals(ManaTier.UNEASY, tiers.tierOf(CELL))

    densityTo(0.40)
    update(60.0)
    update(DWELL)
    assertEquals(ManaTier.STIRRING, tiers.tierOf(CELL))
  }

  @Test
  fun `after a restart the saved field has its tier at once and tells nobody`() {
    densityTo(0.62)

    update(60.0)

    assertEquals(ManaTier.STORMS, tiers.tierOf(CELL))
    assertEquals(emptyList<Any>(), heard)
  }

  @Test
  fun `a place nobody touched sits at the tier of its start density`() {
    assertEquals(ManaTier.CALM, tiers.tierOf(Cell(100, 100)))
  }

  @Test
  fun `places at the corners of tiles on both sides of the origin settle each for itself`() {
    val risen = mapOf(
      Cell(0, 0) to ManaTier.UNEASY,
      Cell(31, 31) to ManaTier.STORMS,
      Cell(32, 0) to ManaTier.STIRRING,
      Cell(-1, -1) to ManaTier.BURN,
      Cell(-32, 31) to ManaTier.OMINOUS,
      Cell(5, -20) to ManaTier.EVENT,
    )
    update(60.0)
    risen.forEach { (cell, tier) -> field.setDelta(cell, tier.from + 0.01 - START) }

    update(60.0)
    update(DWELL)

    assertEquals(risen.map { (cell, tier) -> ManaTiers.Change(cell, ManaTier.CALM, tier) }.toSet(), heard.toSet())
    risen.forEach { (cell, tier) -> assertEquals(tier, tiers.tierOf(cell), "$cell") }
    assertEquals(ManaTier.CALM, tiers.tierOf(Cell(1, 0)))
  }

  @Test
  fun `a place whose change faded away is back at its start density and has to dwell again`() {
    update(60.0)
    densityTo(0.50)
    update(60.0)
    update(DWELL)
    assertEquals(ManaTier.UNEASY, tiers.tierOf(CELL))

    field.keepOnly(emptySet())
    update(60.0)
    assertEquals(ManaTier.CALM, tiers.tierOf(CELL))

    densityTo(0.50)
    update(60.0)
    assertEquals(ManaTier.CALM, tiers.tierOf(CELL))
  }

  @Test
  fun `the start density of a tile is read from the world once`() {
    var reads = 0
    val counted = object : ManaFieldRule.Ground by ground {
      override fun startDensity(cell: Cell): Double {
        reads++
        return START
      }
    }
    val tiers = ManaTiers(field, counted)
    densityTo(0.50)

    repeat(5) { tiers.update(rule, 60.0) }

    assertEquals(ManaField.TILE_CELLS * ManaField.TILE_CELLS, reads)
  }

  private fun densityTo(density: Double) {
    field.setDelta(CELL, density - START)
  }

  private companion object {
    const val START = 0.13
    const val DWELL = 1200.0
    val CELL = Cell(4, 4)
  }
}
