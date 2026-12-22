package net.bestia.zone.cartography.render

import net.bestia.worldgen.render.Viewport
import org.junit.jupiter.api.Test
import kotlin.test.assertTrue

/** Sheets of blank paper with a strip of water down the middle. */
class CoastlineTest {

  private val palette = AtlasPalette.VIVID

  @Test
  fun `a wide water has a dark shore`() {
    val row = rowAcrossWater(widthPixels = 30)

    assertTrue(row.minOf(::lightness) < lightness(palette.waterInk) - 20, "shore ${row.minOf(::lightness)}")
  }

  @Test
  fun `a narrow water is stroked like a river, not in the dark of a shore`() {
    for (width in 1..5) {
      val row = rowAcrossWater(width)

      assertTrue(row.minOf(::lightness) >= lightness(palette.waterInk), "$width px wide: ${row.minOf(::lightness)}")
      assertTrue(row.any { it != PAPER }, "$width px wide: not drawn at all")
    }
  }

  private fun rowAcrossWater(widthPixels: Int): List<Int> {
    val view = Viewport(SIZE / 2.0, SIZE / 2.0, 1.0, SIZE, SIZE)
    val side = SIZE + 2 * TerrainRaster.HALO
    val first = (side - widthPixels) / 2
    val shore = DoubleArray(side * side) { if (it % side in first until first + widthPixels) 1.0 else -1.0 }
    val terrain = TerrainRaster(side, side, DoubleArray(side * side), DoubleArray(side * side), shore, IntArray(side * side))

    val pixels = IntArray(SIZE * SIZE) { PAPER }
    Coastline.apply(pixels, view, terrain, palette)
    return pixels.slice(SIZE / 2 * SIZE until (SIZE / 2 + 1) * SIZE)
  }

  private fun lightness(colour: Int): Int {
    return ((colour ushr 16) and 0xFF) + ((colour ushr 8) and 0xFF) + (colour and 0xFF)
  }

  private companion object {
    const val SIZE = 64
    const val PAPER = 0xFFFFFF
  }
}
