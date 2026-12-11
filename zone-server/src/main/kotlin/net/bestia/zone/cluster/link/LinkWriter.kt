package net.bestia.zone.cluster.link

import io.grpc.Status
import io.grpc.stub.CallStreamObserver
import io.grpc.stub.ClientCallStreamObserver

/**
 * The sending half of one gRPC stream. A gRPC observer takes one call at a time, and answers to calls complete on
 * any thread, so every use goes through here.
 */
class LinkWriter(private val out: CallStreamObserver<ByteArray>) {

  private var ended = false

  /**
   * Sends unless the stream holds more unsent bytes than its ready threshold, the `max-queued-bytes` of the link.
   *
   * @return false when nothing was sent
   */
  @Synchronized
  fun write(bytes: ByteArray): Boolean {
    if (ended || !out.isReady) return false

    out.onNext(bytes)
    return true
  }

  /** Sends [bytes] whether the peer keeps up or not: a handshake step is small and comes once. */
  @Synchronized
  fun writeStep(bytes: ByteArray) {
    if (ended) return

    out.onNext(bytes)
  }

  /** Ends the stream after what was sent. */
  @Synchronized
  fun complete() {
    if (ended) return

    ended = true
    out.onCompleted()
  }

  /** Ends the stream at once; what was not sent yet is dropped. */
  @Synchronized
  fun cancel(reason: String) {
    if (ended) return

    ended = true
    if (out is ClientCallStreamObserver<ByteArray>) {
      out.cancel(reason, null)
    } else {
      out.onError(Status.CANCELLED.withDescription(reason).asRuntimeException())
    }
  }

  /** The other side ended the stream: nothing may be sent on it any more. */
  @Synchronized
  fun ended() {
    ended = true
  }
}
