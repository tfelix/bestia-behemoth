package net.bestia.zone.guild

import org.junit.jupiter.api.Test
import javax.imageio.ImageIO
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HouseSigilsTest {

  @Test
  fun `a house always bears the same arms`() {
    assertEquals(HouseSigils.of(4_711).hash, HouseSigils.of(4_711).hash)
  }

  @Test
  fun `houses bear many different arms`() {
    val arms = (1L..100L).map { HouseSigils.of(it).hash }.toSet()

    // 250 arms to draw from: 100 houses share about 18 of them by chance.
    assertTrue(arms.size >= 70, "${arms.size} arms for 100 houses")
  }

  @Test
  fun `the arms are a shield on a clear ground`() {
    val image = ImageIO.read(HouseSigils.of(4_711).png.inputStream())

    assertEquals(0, image.getRGB(0, 0) ushr 24, "a corner is clear")
    assertEquals(0xFF, image.getRGB(16, 16) ushr 24, "the middle is shield")
  }
}
