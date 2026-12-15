package net.bestia.zone.cluster.link

import io.grpc.MethodDescriptor
import io.grpc.ServerServiceDefinition
import io.grpc.stub.ServerCallStreamObserver
import io.grpc.stub.ServerCalls
import io.grpc.stub.StreamObserver
import java.io.ByteArrayInputStream
import java.io.InputStream

/**
 * The one gRPC method of the node link: a stream in each direction, carrying [LinkWire] bytes. Declared here
 * rather than in a `.proto`, because gRPC sees only bytes.
 */
object LinkService {

  private const val NAME = "bestia.zone.NodeLink"

  val OPEN: MethodDescriptor<ByteArray, ByteArray> = MethodDescriptor.newBuilder(Bytes, Bytes)
    .setType(MethodDescriptor.MethodType.BIDI_STREAMING)
    .setFullMethodName(MethodDescriptor.generateFullMethodName(NAME, "Open"))
    .build()

  /** @param open what takes the messages of one stream another node opened */
  fun definition(open: (ServerCallStreamObserver<ByteArray>) -> StreamObserver<ByteArray>): ServerServiceDefinition {
    val handler = ServerCalls.asyncBidiStreamingCall<ByteArray, ByteArray> { out -> open(out as ServerCallStreamObserver<ByteArray>) }

    return ServerServiceDefinition.builder(NAME).addMethod(OPEN, handler).build()
  }

  private object Bytes : MethodDescriptor.Marshaller<ByteArray> {

    override fun stream(value: ByteArray): InputStream {
      return ByteArrayInputStream(value)
    }

    override fun parse(stream: InputStream): ByteArray {
      return stream.use { it.readAllBytes() }
    }
  }
}
