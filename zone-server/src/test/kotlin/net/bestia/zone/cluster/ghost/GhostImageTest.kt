package net.bestia.zone.cluster.ghost

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

class GhostImageTest {

  @Test
  fun `an image comes back as it was sent`() {
    val sent = GhostImage(entityId = -77L, components = listOf(byteArrayOf(1, 2, 3), byteArrayOf(), byteArrayOf(9)))

    val received = GhostImage.decode(sent.encode())

    assertEquals(-77L, received.entityId)
    assertEquals(3, received.components.size)
    assertContentEquals(byteArrayOf(1, 2, 3), received.components[0])
    assertContentEquals(byteArrayOf(), received.components[1])
    assertContentEquals(byteArrayOf(9), received.components[2])
  }
}
