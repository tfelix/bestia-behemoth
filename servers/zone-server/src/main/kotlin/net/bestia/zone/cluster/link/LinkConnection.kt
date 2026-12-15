package net.bestia.zone.cluster.link

import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

/**
 * One gRPC stream between this node and [peer] that finished its handshake. Writes may come from any thread, and
 * a gRPC stream takes one at a time.
 */
class LinkConnection(
  val peer: LinkPeer,
  val stream: LinkStream,
  private val writer: LinkWriter,
) {

  private val closed = AtomicBoolean()
  private val closeListeners = CopyOnWriteArrayList<() -> Unit>()

  val isOpen: Boolean
    get() {
      return !closed.get()
    }

  /** @return false when the connection is closed or [peer] does not keep up; nothing was sent */
  fun write(bytes: ByteArray): Boolean {
    return !closed.get() && writer.write(bytes)
  }

  /** Ends the stream from this side. */
  fun close(reason: String) {
    if (!closed.compareAndSet(false, true)) return

    writer.cancel(reason)
    closeListeners.forEach { it() }
  }

  /** The other side ended the stream, or it broke. */
  fun ended() {
    if (!closed.compareAndSet(false, true)) return

    closeListeners.forEach { it() }
  }

  /** Runs at once when the connection is closed already. */
  fun whenClosed(listener: () -> Unit) {
    closeListeners += listener
    if (closed.get() && closeListeners.remove(listener)) listener()
  }
}
