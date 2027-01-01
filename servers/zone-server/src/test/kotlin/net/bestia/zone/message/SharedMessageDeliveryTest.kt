package net.bestia.zone.message

import io.mockk.every
import io.mockk.mockk
import io.netty.buffer.ByteBuf
import io.netty.buffer.ByteBufAllocator
import io.netty.buffer.UnpooledByteBufAllocator
import io.netty.channel.embedded.EmbeddedChannel
import net.bestia.protocol.EnvelopeProto
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.socket.BigEndianLengthFieldPrepender
import net.bestia.zone.socket.ChannelRegistry
import net.bestia.zone.socket.SharedEventEncoder
import net.bestia.zone.socket.SocketServerConfig
import net.bestia.zone.socket.SocketTraffic
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** One event for many accounts, from the processor through the outbox to the sockets. */
class SharedMessageDeliveryTest {

  /** Every buffer a send makes comes from here, so what is still in use at the end was leaked. */
  private val buffers = UnpooledByteBufAllocator(false)

  private class Client(alloc: ByteBufAllocator) {
    val channel = EmbeddedChannel(BigEndianLengthFieldPrepender(), SharedEventEncoder(SocketTraffic())).apply { config().allocator = alloc }
  }

  private class CountedSMSG(private val number: Long) : SMSG {
    var serialisations = 0

    override fun toBnetEnvelope(): EnvelopeProto.Envelope {
      serialisations++
      return envelopeOf(number)
    }
  }

  private val world = testWorld()
  private val mob = world.createEntity { }
  private val registry = ChannelRegistry(SocketServerConfig("127.0.0.1", 0, 30L, emptyList()))
  private val outbox = TickOutbox(registry)
  private val clients = (1L..3L).associateWith { accountId ->
    Client(buffers).also { registry.registerChannel(accountId, it.channel) }
  }
  private val recipients = mockk<Recipients> {
    every { observersOf(any(), any()) } returns clients.keys + OFFLINE
  }
  private val processor = OutMessageProcessor(recipients, registry, outbox)

  @Test
  fun `on the tick every account gets it once, in the order sent, from one serialisation`() {
    val shared = CountedSMSG(2)

    outbox.collect {
      processor.sendToPlayer(1L, CountedSMSG(1))
      processor.sendToObserversOf(world, mob, shared)
      processor.sendToPlayer(1L, CountedSMSG(3))
    }

    assertEquals(1, shared.serialisations)
    assertEquals(listOf(1L, 2L, 3L), clients.getValue(1L).received())
    assertEquals(listOf(2L), clients.getValue(2L).received())
    assertNoBufferLeft()
  }

  @Test
  fun `off the tick it goes out at once, from one serialisation`() {
    val shared = CountedSMSG(7)

    processor.sendToObserversOf(world, mob, shared)

    assertEquals(1, shared.serialisations)
    clients.values.forEach { assertEquals(listOf(7L), it.received()) }
    assertNoBufferLeft()
  }

  @Test
  fun `a channel that closed or stopped reading neither leaks its buffer nor holds up the others`() {
    clients.getValue(1L).channel.close()
    clients.getValue(2L).channel.unsafe().outboundBuffer().setUserDefinedWritability(1, false)

    outbox.collect { processor.sendToObserversOf(world, mob, CountedSMSG(9)) }

    assertEquals(emptyList(), clients.getValue(1L).received())
    assertEquals(listOf(9L), clients.getValue(2L).received(), "an event is not sent again, so a busy channel queues it")
    assertEquals(listOf(9L), clients.getValue(3L).received())
    assertNoBufferLeft()
  }

  @Test
  fun `a channel that closes between the check and the write releases the buffer`() {
    val channel = clients.getValue(1L).channel
    val closing = object : SMSG {
      override fun toBnetEnvelope(): EnvelopeProto.Envelope {
        channel.close()
        return envelopeOf(1)
      }
    }

    processor.sendToObserversOf(world, mob, closing)

    assertFalse(channel.isActive, "the channel must have closed while its message was being made")
    assertEquals(emptyList(), clients.getValue(1L).received())
    assertEquals(listOf(1L), clients.getValue(2L).received())
    assertEquals(listOf(1L), clients.getValue(3L).received())
    assertNoBufferLeft()
  }

  private fun Client.received(): List<Long> {
    return generateSequence { channel.readOutbound<ByteBuf>() }.map { frame ->
      try {
        val body = ByteArray(frame.readInt()).also { frame.readBytes(it) }
        assertEquals(0, frame.readableBytes(), "the length prefix must cover the whole frame")
        EnvelopeProto.Envelope.parseFrom(body).announcement.getArgs(0).toLong()
      } finally {
        frame.release()
      }
    }.toList()
  }

  private fun assertNoBufferLeft() {
    clients.values.forEach { it.received() }
    assertEquals(0L, buffers.metric().usedHeapMemory() + buffers.metric().usedDirectMemory())
  }

  private companion object {
    const val OFFLINE = 99L

    fun envelopeOf(number: Long): EnvelopeProto.Envelope {
      return AnnouncementSMSG(AnnouncementSMSG.Announcement.GM, listOf(number.toString())).toBnetEnvelope()
    }
  }
}
