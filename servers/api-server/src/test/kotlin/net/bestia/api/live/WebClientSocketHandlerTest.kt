package net.bestia.api.live

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.bus.contract.ZoneEvent
import net.bestia.bus.valkey.ValkeyStreamReader
import org.junit.jupiter.api.Test
import org.springframework.web.socket.CloseStatus
import org.springframework.web.socket.TextMessage
import org.springframework.web.socket.WebSocketSession
import java.time.Clock
import java.time.Instant
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class WebClientSocketHandlerTest {

  private var now = Instant.parse("2026-12-25T12:00:00Z")
  private val clock = mockk<Clock> { every { instant() } answers { now } }
  private val sessions = mockk<LiveSessions>(relaxed = true)
  private val events = mockk<ValkeyStreamReader<ZoneEvent>>(relaxed = true) {
    every { since(any(), any(), any()) } returns emptyList()
    every { newestId() } returns "9-0"
  }
  private val handler = WebClientSocketHandler(
    verifier = mockk(relaxed = true),
    sessions = sessions,
    appPresence = mockk(relaxed = true),
    events = events,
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

  @Test
  fun `a socket is told when events before its replay may be gone`() {
    every { events.hasDroppedAfter("1-0") } returns true
    every { events.hasDroppedAfter("5-0") } returns false

    assertTrue(readyAfter(lastEventId = "1-0").gap)
    assertFalse(readyAfter(lastEventId = "5-0").gap)
  }

  private fun readyAfter(lastEventId: String): WebClientSocketHandler.Ready {
    val frames = mutableListOf<Any>()
    every { sessions.send(any<SocketOutbox>(), capture(frames)) } returns Unit
    every { socket.attributes } returns HashMap()

    handler.handleMessage(socket, TextMessage("""{"type":"auth","token":"token","lastEventId":"$lastEventId"}"""))

    return assertIs<WebClientSocketHandler.Ready>(frames.single())
  }
}
