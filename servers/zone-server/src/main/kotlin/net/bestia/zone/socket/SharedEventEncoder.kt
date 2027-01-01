package net.bestia.zone.socket

import io.netty.buffer.ByteBuf
import io.netty.channel.ChannelHandlerContext
import io.netty.handler.codec.MessageToByteEncoder
import net.bestia.zone.message.SharedSMSG

/**
 * Copies an event that goes to many accounts into each one's stream on the connection's own thread. In a crowd
 * everybody gets everybody's events, and all those copies together are too much for the tick that sends them.
 */
class SharedEventEncoder(private val traffic: SocketTraffic) : MessageToByteEncoder<SharedSMSG>() {

  override fun allocateBuffer(ctx: ChannelHandlerContext, msg: SharedSMSG, preferDirect: Boolean): ByteBuf {
    return ctx.alloc().ioBuffer(EnvelopeFraming.LENGTH_FIELD_BYTES + msg.encoded.size)
  }

  override fun encode(ctx: ChannelHandlerContext, msg: SharedSMSG, out: ByteBuf) {
    out.writeInt(msg.encoded.size)
    out.writeBytes(msg.encoded)
    traffic.sent(msg.toBnetEnvelope().messageCase, out.readableBytes())
  }
}
