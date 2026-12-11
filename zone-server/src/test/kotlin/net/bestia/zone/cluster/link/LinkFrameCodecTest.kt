package net.bestia.zone.cluster.link

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull

class LinkFrameCodecTest {

  private val payload = byteArrayOf(1, 2, 3)

  @Test
  fun `a message comes back as it was`() {
    val back = LinkFrameCodec.decode(LinkFrameCodec.encode(LinkFrame.Message(LinkTopic.ECHO, payload)))

    assertIs<LinkFrame.Message>(back)
    assertEquals(LinkTopic.ECHO, back.topic)
    assertContentEquals(payload, back.payload)
  }

  @Test
  fun `a request keeps its call id`() {
    val back = LinkFrameCodec.decode(LinkFrameCodec.encode(LinkFrame.Request(Long.MAX_VALUE, LinkTopic.ECHO, payload)))

    assertIs<LinkFrame.Request>(back)
    assertEquals(Long.MAX_VALUE, back.callId)
    assertContentEquals(payload, back.payload)
  }

  @Test
  fun `an answer and a refusal are told apart`() {
    val answer = LinkFrameCodec.decode(LinkFrameCodec.encode(LinkFrame.Response(7, failure = null, payload)))
    val refusal = LinkFrameCodec.decode(LinkFrameCodec.encode(LinkFrame.Response(7, "no such den", ByteArray(0))))

    assertIs<LinkFrame.Response>(answer)
    assertNull(answer.failure)
    assertContentEquals(payload, answer.payload)
    assertIs<LinkFrame.Response>(refusal)
    assertEquals("no such den", refusal.failure)
  }

  @Test
  fun `an empty payload is a frame`() {
    val back = LinkFrameCodec.decode(LinkFrameCodec.encode(LinkFrame.Message(LinkTopic.ECHO, ByteArray(0))))

    assertIs<LinkFrame.Message>(back)
    assertEquals(0, back.payload.size)
  }

  @Test
  fun `bytes that are no frame are refused`() {
    assertFailsWith<LinkProtocolException> { LinkFrameCodec.decode(byteArrayOf(99)) }
    assertFailsWith<LinkProtocolException> { LinkFrameCodec.decode(byteArrayOf(1, 0)) }
    assertFailsWith<LinkProtocolException> { LinkFrameCodec.decode(byteArrayOf(1, 0, 0, 0, 0)) }
    assertFailsWith<LinkProtocolException> { LinkFrameCodec.decode(ByteArray(0)) }
  }
}
