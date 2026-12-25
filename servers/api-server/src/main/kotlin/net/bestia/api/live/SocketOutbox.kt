package net.bestia.api.live

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.api.metrics.LiveMetrics
import org.springframework.web.socket.CloseStatus
import org.springframework.web.socket.TextMessage
import org.springframework.web.socket.WebSocketMessage
import org.springframework.web.socket.WebSocketSession
import java.util.concurrent.Executor

/**
 * Sends the frames of one socket, in order and never on the caller's thread: a phone on a bad line holds up nobody
 * but itself. One that falls too far behind is closed; the app then reconnects and asks for what it missed.
 */
class SocketOutbox(
  private val socket: WebSocketSession,
  private val threads: Executor,
  private val metrics: LiveMetrics,
) {

  // All three guarded by [waiting].
  private val waiting = ArrayDeque<WebSocketMessage<*>>()
  private var isSending = false
  private var isClosed = false

  fun offer(message: WebSocketMessage<*>) {
    synchronized(waiting) {
      if (isClosed) return
      if (waiting.size >= MAX_WAITING) {
        metrics.sendFailed(LiveMetrics.SendFailure.OVERFLOW)
        close(CloseStatus.SESSION_NOT_RELIABLE)
        return
      }

      waiting.addLast(message)
      if (!isSending) {
        isSending = true
        threads.execute(::sendWaiting)
      }
    }
  }

  /** Does not wait for the frames before it, since those may be what does not get through. */
  fun close(status: CloseStatus) {
    synchronized(waiting) {
      if (isClosed) return
      isClosed = true
      waiting.clear()
    }

    threads.execute {
      try {
        socket.close(status)
      } catch (e: Exception) {
        LOG.debug { "Closing socket ${socket.id} failed: ${e.message}" }
      }
    }
  }

  private fun sendWaiting() {
    while (true) {
      val next = nextOrDone() ?: return
      try {
        socket.sendMessage(next)
        if (next is TextMessage) metrics.frameSent()
      } catch (e: Exception) {
        metrics.sendFailed(LiveMetrics.SendFailure.OTHER)
        LOG.debug { "Sending to socket ${socket.id} failed: ${e.message}" }
        close(CloseStatus.SESSION_NOT_RELIABLE)
      }
    }
  }

  private fun nextOrDone(): WebSocketMessage<*>? {
    return synchronized(waiting) {
      val next = waiting.removeFirstOrNull()
      isSending = next != null
      next
    }
  }

  companion object {
    /** Room for a full replay and a busy guild chat on top. */
    const val MAX_WAITING = 1_000
    private val LOG = KotlinLogging.logger { }
  }
}
