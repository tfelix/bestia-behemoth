package net.bestia.zone.cluster.relay

import net.bestia.account.Authority
import net.bestia.zone.cluster.link.LinkProtocolException
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class RelayCodecTest {

  @Test
  fun `envelopes for clients keep their accounts and their order`() {
    val message = RelayMessage.ToClients(longArrayOf(7, Long.MAX_VALUE), listOf(byteArrayOf(1), ByteArray(0), byteArrayOf(2, 3)), skipBusy = true)

    val back = RelayCodec.toClients(RelayCodec.encode(message))

    assertContentEquals(longArrayOf(7, Long.MAX_VALUE), back.accountIds)
    assertEquals(listOf(listOf<Byte>(1), emptyList(), listOf<Byte>(2, 3)), back.envelopes.map { it.toList() })
    assertTrue(back.skipBusy)
  }

  @Test
  fun `a connection report keeps authorities and ticket`() {
    val back = RelayCodec.connected(RelayCodec.encode(RelayMessage.Connected(9, Authority.entries.toSet(), "9.secret")))

    assertEquals(9, back.accountId)
    assertEquals(Authority.entries.toSet(), back.authorities)
    assertEquals("9.secret", back.httpTicket)
  }

  @Test
  fun `a client envelope, a disconnect and a close come back as they were`() {
    val fromClient = RelayCodec.fromClient(RelayCodec.encode(RelayMessage.FromClient(4, byteArrayOf(5, 6))))
    val disconnected = RelayCodec.disconnected(RelayCodec.encode(RelayMessage.Disconnected(4)))
    val close = RelayCodec.close(RelayCodec.encode(RelayMessage.Close(4, "KICKED")))

    assertEquals(4, fromClient.accountId)
    assertContentEquals(byteArrayOf(5, 6), fromClient.envelope)
    assertEquals(4, disconnected.accountId)
    assertEquals("KICKED", close.reason)
  }

  @Test
  fun `a count that promises more than the bytes hold is refused`() {
    val lying = RelayCodec.encode(RelayMessage.ToClients(longArrayOf(1), emptyList(), skipBusy = false))
    lying[1] = 0x7F

    assertFailsWith<LinkProtocolException> { RelayCodec.toClients(lying) }
    assertFailsWith<LinkProtocolException> { RelayCodec.disconnected(ByteArray(3)) }
  }
}
