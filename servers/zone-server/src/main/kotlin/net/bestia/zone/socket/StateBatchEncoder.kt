package net.bestia.zone.socket

import io.netty.buffer.ByteBuf
import io.netty.channel.ChannelHandlerContext
import io.netty.handler.codec.MessageToByteEncoder
import net.bestia.protocol.EnvelopeProto.Envelope.MessageCase
import net.bestia.zone.message.StateBatchSMSG

/**
 * Puts a state batch together on the connection's own thread. In a crowd every batch holds an update of everybody in
 * it, so all batches together are too much copying for the tick that sends them.
 */
class StateBatchEncoder(private val traffic: SocketTraffic) : MessageToByteEncoder<StateBatchSMSG>() {

  override fun allocateBuffer(ctx: ChannelHandlerContext, msg: StateBatchSMSG, preferDirect: Boolean): ByteBuf {
    return ctx.alloc().ioBuffer(EnvelopeFraming.frameSize(msg))
  }

  override fun encode(ctx: ChannelHandlerContext, msg: StateBatchSMSG, out: ByteBuf) {
    EnvelopeFraming.writeFrame(msg, out)
    traffic.sent(MessageCase.STATE_BATCH, out.readableBytes())
  }
}
