package net.bestia.zone.master.bestia

import net.bestia.zone.geometry.Vec3L
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import kotlin.test.assertEquals
import kotlin.test.assertNull

class BestiaSightingTest {

  @Test
  fun `a sighting reads back as it was written`() {
    val activity = BestiaActivity("CRAFTING", item = "plank", done = 0, total = 4, station = "SAWMILL")

    val read = sentOver(BestiaSighting(5L, 77L, level = 12, position = Vec3L(-3, 40, 2), activity = activity))

    assertEquals(5L, read.playerBestiaId)
    assertEquals(77L, read.entityId)
    assertEquals(12, read.level)
    assertEquals(Vec3L(-3, 40, 2), read.position)
    assertEquals(activity, read.activity)
  }

  @Test
  fun `a bestia without a status line has none on the other side`() {
    val read = sentOver(BestiaSighting(5L, 77L, level = 1, position = Vec3L.ZERO, activity = null))

    assertNull(read.activity)
  }

  private fun sentOver(sighting: BestiaSighting): BestiaSighting {
    val bytes = ByteArrayOutputStream()
    DataOutputStream(bytes).use(sighting::writeTo)

    return BestiaSighting.readFrom(DataInputStream(ByteArrayInputStream(bytes.toByteArray())))
  }
}
