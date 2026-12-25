package net.bestia.api.live

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.mockk.verifyOrder
import net.bestia.api.metrics.LiveMetrics
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.web.socket.CloseStatus
import org.springframework.web.socket.TextMessage
import org.springframework.web.socket.WebSocketSession
import java.time.Instant
import java.util.concurrent.CountDownLatch

class LiveSessionsTest {

  private val registry = SimpleMeterRegistry()
  private val sessions = LiveSessions(LiveMetrics(registry), registry)
  private val lineIsBack = CountDownLatch(1)

  private val stuck = socketOf(STUCK_ACCOUNT).also { every { it.sendMessage(any()) } answers { lineIsBack.await() } }
  private val healthy = socketOf(HEALTHY_ACCOUNT)

  @AfterEach
  fun freeTheStuckSocket() {
    lineIsBack.countDown()
  }

  @Test
  fun `a socket that takes nothing holds up nobody else`() {
    sessions.send(STUCK_ACCOUNT, "event")
    sessions.send(HEALTHY_ACCOUNT, "event")

    verify(timeout = WAIT_MILLIS) { healthy.sendMessage(TextMessage("\"event\"")) }
  }

  @Test
  fun `a socket too far behind is closed, so that the app comes back and asks again`() {
    repeat(SocketOutbox.MAX_WAITING + 2) { sessions.send(STUCK_ACCOUNT, "event") }

    verify(timeout = WAIT_MILLIS) { stuck.close(CloseStatus.SESSION_NOT_RELIABLE) }
  }

  @Test
  fun `frames arrive in the order they were sent`() {
    repeat(100) { sessions.send(HEALTHY_ACCOUNT, it) }

    verify(timeout = WAIT_MILLIS, exactly = 100) { healthy.sendMessage(any()) }
    verifyOrder { repeat(100) { healthy.sendMessage(TextMessage("$it")) } }
  }

  private fun socketOf(account: Long): WebSocketSession {
    val socket = mockk<WebSocketSession>(relaxed = true)
    every { socket.id } returns "socket-$account"
    sessions.add(account, socket, issuedAt = Instant.now(), expiresAt = Instant.now().plusSeconds(60))
    return socket
  }

  private companion object {
    const val STUCK_ACCOUNT = 1L
    const val HEALTHY_ACCOUNT = 2L
    const val WAIT_MILLIS = 5_000L
  }
}
