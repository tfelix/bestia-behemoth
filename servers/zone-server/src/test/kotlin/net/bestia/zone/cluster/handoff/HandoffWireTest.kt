package net.bestia.zone.cluster.handoff

import net.bestia.zone.ecs.codec.EntityImage
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs

class HandoffWireTest {

  @Test
  fun `an offer comes back as it was sent`() {
    val image = EntityImage(
      id = 77L,
      components = listOf(byteArrayOf(1, 2), byteArrayOf()),
      luggage = mapOf("some.Agent" to byteArrayOf(9, 9, 9)),
      leftBehind = listOf("stays.Here"),
    )

    val received = HandoffOffer.decode(HandoffOffer(image, chunkX = 64, chunkY = -3, viewers = longArrayOf(5, 6)).encode())

    assertEquals(64 to -3, received.chunkX to received.chunkY)
    assertContentEquals(longArrayOf(5, 6), received.viewers)
    assertEquals(77L, received.image.id)
    assertContentEquals(byteArrayOf(1, 2), received.image.components[0])
    assertContentEquals(byteArrayOf(), received.image.components[1])
    assertContentEquals(byteArrayOf(9, 9, 9), received.image.luggage["some.Agent"])
  }

  @Test
  fun `an answer comes back as it was sent`() {
    val taken = HandoffAnswer.decode(HandoffAnswer.Taken(longArrayOf(5)).encode())

    assertContentEquals(longArrayOf(5), assertIs<HandoffAnswer.Taken>(taken).unseen)
    assertEquals(HandoffAnswer.NotMyGround, HandoffAnswer.decode(HandoffAnswer.NotMyGround.encode()))
  }
}
