package net.bestia.zone.cluster.link

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull

class LinkWireTest {

  private val payload = byteArrayOf(1, 2, 3)

  @Test
  fun `a message comes back as it was`() {
    val back = LinkWire.frameOf(LinkWire.encode(LinkFrame.Message(LinkTopic.ECHO, payload)))

    assertIs<LinkFrame.Message>(back)
    assertEquals(LinkTopic.ECHO, back.topic)
    assertContentEquals(payload, back.payload)
  }

  @Test
  fun `a request keeps its call id`() {
    val back = LinkWire.frameOf(LinkWire.encode(LinkFrame.Request(Long.MAX_VALUE, LinkTopic.ECHO, payload)))

    assertIs<LinkFrame.Request>(back)
    assertEquals(Long.MAX_VALUE, back.callId)
    assertContentEquals(payload, back.payload)
  }

  @Test
  fun `an answer and a refusal are told apart`() {
    val answer = LinkWire.frameOf(LinkWire.encode(LinkFrame.Response(7, failure = null, payload)))
    val refusal = LinkWire.frameOf(LinkWire.encode(LinkFrame.Response(7, "no such den", ByteArray(0))))

    assertIs<LinkFrame.Response>(answer)
    assertNull(answer.failure)
    assertContentEquals(payload, answer.payload)
    assertIs<LinkFrame.Response>(refusal)
    assertEquals("no such den", refusal.failure)
  }

  @Test
  fun `an empty payload is a frame`() {
    val back = LinkWire.frameOf(LinkWire.encode(LinkFrame.Message(LinkTopic.ECHO, ByteArray(0))))

    assertIs<LinkFrame.Message>(back)
    assertEquals(0, back.payload.size)
  }

  @Test
  fun `a handshake step keeps what it claims`() {
    val hello = LinkWire.stepOf(LinkWire.encode(LinkHandshake.Hello(LinkPeer(2, 9), to = 1, LinkStream.RELAY, payload)))

    assertIs<LinkHandshake.Hello>(hello)
    assertEquals(LinkPeer(2, 9), hello.from)
    assertEquals(1, hello.to)
    assertEquals(LinkStream.RELAY, hello.stream)
    assertContentEquals(payload, hello.proof)
  }

  @Test
  fun `bytes that are no frame are refused`() {
    assertFailsWith<LinkProtocolException> { LinkWire.frameOf(byteArrayOf(99)) }
    assertFailsWith<LinkProtocolException> { LinkWire.frameOf(ByteArray(0)) }
    assertFailsWith<LinkProtocolException> { LinkWire.frameOf(LinkWire.encode(LinkHandshake.Welcome(1))) }
    assertFailsWith<LinkProtocolException> { LinkWire.stepOf(LinkWire.encode(LinkFrame.Message(LinkTopic.ECHO, payload))) }
  }
}
