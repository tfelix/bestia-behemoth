package net.bestia.zone.cluster.handoff

import net.bestia.zone.ecs.codec.EntityImage
import net.bestia.account.Authority
import net.bestia.worldgen.core.ChunkPos
import net.bestia.zone.session.ConnectionInfoService.PlayerEntity
import kotlin.test.Test
import kotlin.test.assertNull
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

    val offer = HandoffOffer(listOf(Traveller(image, viewers = longArrayOf(5, 6))), chunkX = 64, chunkY = -3)

    val received = HandoffOffer.decode(offer.encode())

    assertEquals(64 to -3, received.chunkX to received.chunkY)
    assertNull(received.session)
    val traveller = received.travellers.single()
    assertContentEquals(longArrayOf(5, 6), traveller.viewers)
    assertEquals(77L, traveller.image.id)
    assertContentEquals(byteArrayOf(1, 2), traveller.image.components[0])
    assertContentEquals(byteArrayOf(), traveller.image.components[1])
    assertContentEquals(byteArrayOf(9, 9, 9), traveller.image.luggage["some.Agent"])
  }

  @Test
  fun `a session travels with its offer`() {
    val session = SessionImage(
      accountId = 3L,
      authorities = setOf(Authority.entries.first()),
      httpTicket = "ticket",
      gatewayNodeId = 31,
      masterId = 8L,
      masterEntityId = 77L,
      activeEntityId = 78L,
      owned = listOf(PlayerEntity(playerBestiaId = 4L, entityId = 78L)),
      announced = listOf(ChunkPos(1, 2, 0), ChunkPos(-1, 2, 1)),
      sent = listOf(ChunkPos(1, 2, 0)),
      masterCopy = MasterCopy(ownerNodeId = 31, image = byteArrayOf(1, 2, 3)),
      moveId = 99L,
    )

    val received = HandoffOffer.decode(HandoffOffer(emptyList(), 0, 0, session).encode()).session!!

    assertEquals(3L, received.accountId)
    assertEquals(session.authorities, received.authorities)
    assertEquals("ticket" to 31, received.httpTicket to received.gatewayNodeId)
    assertEquals(Triple(8L, 77L, 78L), Triple(received.masterId, received.masterEntityId, received.activeEntityId))
    assertEquals(session.owned, received.owned)
    assertEquals(session.announced, received.announced)
    assertEquals(session.sent, received.sent)
    assertEquals(99L, received.moveId)
    assertEquals(31, received.masterCopy!!.ownerNodeId)
    assertContentEquals(byteArrayOf(1, 2, 3), received.masterCopy!!.image)
  }

  @Test
  fun `an answer comes back as it was sent`() {
    val taken = HandoffAnswer.decode(HandoffAnswer.Taken(mapOf(77L to longArrayOf(5))).encode())

    assertContentEquals(longArrayOf(5), assertIs<HandoffAnswer.Taken>(taken).unseen[77L])
    assertEquals(HandoffAnswer.Refused, HandoffAnswer.decode(HandoffAnswer.Refused.encode()))
  }
}
