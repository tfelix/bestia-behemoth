package net.bestia.loadtest

import net.bestia.bnet.proto.EnvelopeProto.Envelope
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicLong

/** One game socket: envelopes behind a 4-byte big-endian length, as `BnetSocket.cs` speaks it. */
class GameConnection(
  host: String,
  port: Int,
  sourceAddress: InetAddress?,
  private val bytesReceived: AtomicLong
) : Closeable {

  private val socket = Socket()
  private val input: DataInputStream
  private val output: DataOutputStream

  init {
    socket.tcpNoDelay = true
    if (sourceAddress != null) {
      socket.bind(InetSocketAddress(sourceAddress, 0))
    }
    socket.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MILLIS)
    input = DataInputStream(socket.getInputStream().buffered())
    output = DataOutputStream(socket.getOutputStream().buffered())
  }

  fun send(build: Envelope.Builder.() -> Unit) {
    val frame = Envelope.newBuilder().apply(build).build().toByteArray()
    synchronized(output) {
      output.writeInt(frame.size)
      output.write(frame)
      output.flush()
    }
  }

  /** Blocks until the next envelope; throws when the zone closes the socket. */
  fun receive(): Envelope {
    val length = input.readInt()
    val frame = input.readNBytes(length)
    bytesReceived.addAndGet(LENGTH_BYTES + length.toLong())
    return Envelope.parseFrom(frame)
  }

  override fun close() {
    socket.close()
  }

  private companion object {
    const val CONNECT_TIMEOUT_MILLIS = 10_000
    const val LENGTH_BYTES = 4
  }
}
