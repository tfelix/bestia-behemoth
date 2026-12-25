package net.bestia.api.live

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.Test
import org.springframework.web.socket.CloseStatus
import org.springframework.web.socket.TextMessage
import org.springframework.web.socket.WebSocketSession
import java.time.Clock
import java.time.Instant

class WebClientSocketHandlerTest {

  private var now = Instant.parse("2026-12-25T12:00:00Z")
  private val clock = mockk<Clock> { every { instant() } answers { now } }
  private val handler = WebClientSocketHandler(
    verifier = mockk(relaxed = true),
    sessions = mockk(relaxed = true),
    appPresence = mockk(relaxed = true),
    events = mockk(relaxed = true),
    metrics = mockk(relaxed = true),
    clock = clock,
  )
  private val socket = mockk<WebSocketSession>(relaxed = true)

  @Test
  fun `a socket that never says whose it is gets closed`() {
    handler.afterConnectionEstablished(socket)

    now = now.plusSeconds(5)
    handler.closeSilent()
    verify(exactly = 0) { socket.close(any()) }

    now = now.plusSeconds(10)
    handler.closeSilent()
    verify(exactly = 1) { socket.close(CloseStatus(4000, "unauthorized")) }
  }

  @Test
  fun `a socket that signed in stays open`() {
    every { socket.attributes } returns HashMap()
    handler.afterConnectionEstablished(socket)
    handler.handleMessage(socket, TextMessage("""{"type":"auth","token":"token"}"""))

    now = now.plusSeconds(60)
    handler.closeSilent()

    verify(exactly = 0) { socket.close(any()) }
  }
}
