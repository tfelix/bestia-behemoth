package net.bestia.zone.guild

import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.random.Random

/**
 * The arms of a ruling house of the history, drawn as a guild emblem: a shield whose field is split one way, with a
 * charge on it. The field holds a metal and a colour, and the charge takes the other one wherever it lies, so it
 * always stands out. The house's name seed draws it, so a house bears the same arms in every world it appears in.
 */
object HouseSigils {

  private enum class Division { PLAIN, PER_PALE, PER_FESS, PER_BEND, QUARTERLY }

  private enum class Charge { ROUNDEL, CROSS, SALTIRE, LOZENGE, CHEVRON }

  private val METALS = intArrayOf(0xE8C547, 0xE4E4E4)
  private val COLOURS = intArrayOf(0xB3261E, 0x2B4C9B, 0x2E7D32, 0x262626, 0x6A1B9A)
  private const val OUTLINE = 0x141414

  private const val SIZE = EmblemImage.SIZE
  private const val CENTRE = 15.5

  fun of(nameSeed: Long): EmblemImage.Clean {
    val random = Random(nameSeed)
    val metal = METALS[random.nextInt(METALS.size)]
    val colour = COLOURS[random.nextInt(COLOURS.size)]
    val division = Division.entries[random.nextInt(Division.entries.size)]
    val charge = Charge.entries[random.nextInt(Charge.entries.size)]

    val image = BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_ARGB)
    for (y in 0 until SIZE) {
      for (x in 0 until SIZE) {
        if (!onShield(x, y)) {
          continue
        }
        val onMetal = onMetalHalf(division, x, y) != onCharge(charge, x, y)
        val rgb = when {
          isEdge(x, y) -> OUTLINE
          onMetal -> metal
          else -> colour
        }
        image.setRGB(x, y, OPAQUE or rgb)
      }
    }

    return requireNotNull(EmblemImage.cleanOrNull(pngOf(image))) { "The arms of seed $nameSeed are no valid emblem" }
  }

  /** A heater shield: straight sides, a round point at the bottom. */
  private fun onShield(x: Int, y: Int): Boolean {
    if (x !in 3..28 || y !in 2..29) {
      return false
    }
    if (y <= 16) {
      return true
    }
    val dx = (x - CENTRE) / 13.0
    val dy = (y - 16.0) / 14.0

    return dx * dx + dy * dy <= 1.0
  }

  private fun isEdge(x: Int, y: Int): Boolean {
    return !onShield(x - 1, y) || !onShield(x + 1, y) || !onShield(x, y - 1) || !onShield(x, y + 1)
  }

  /** On a plain field everything is colour, so the charge is metal. */
  private fun onMetalHalf(division: Division, x: Int, y: Int): Boolean {
    return when (division) {
      Division.PLAIN -> false
      Division.PER_PALE -> x < 16
      Division.PER_FESS -> y < 15
      Division.PER_BEND -> x > y
      Division.QUARTERLY -> (x < 16) != (y < 15)
    }
  }

  private fun onCharge(charge: Charge, x: Int, y: Int): Boolean {
    val dx = x - CENTRE
    val dy = y - 14.5

    return when (charge) {
      Charge.ROUNDEL -> dx * dx + dy * dy <= 36.0
      Charge.CROSS -> abs(dx) <= 2.0 || abs(dy) <= 2.0
      Charge.SALTIRE -> abs(dx - dy) <= 2.5 || abs(dx + dy) <= 2.5
      Charge.LOZENGE -> abs(dx) + abs(dy) <= 8.0
      Charge.CHEVRON -> (dy + abs(dx)).let { it >= -1.0 && it <= 4.0 }
    }
  }

  private fun pngOf(image: BufferedImage): ByteArray {
    return ByteArrayOutputStream().use { out ->
      ImageIO.write(image, "png", out)
      out.toByteArray()
    }
  }

  private const val OPAQUE = 0xFF shl 24
}
