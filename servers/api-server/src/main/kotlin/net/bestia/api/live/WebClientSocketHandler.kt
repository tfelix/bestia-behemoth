package net.bestia.api.live

import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.fasterxml.jackson.module.kotlin.readValue
import net.bestia.api.auth.WebClientTokenVerifier
import net.bestia.api.metrics.LiveMetrics
import net.bestia.bus.contract.ZoneEvent
import net.bestia.bus.valkey.ValkeyStreamReader
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.web.socket.CloseStatus
import org.springframework.web.socket.TextMessage
import org.springframework.web.socket.WebSocketSession
import org.springframework.web.socket.handler.TextWebSocketHandler
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

/**
 * `/v1/web-client/ws`. The first frame must be `{"type":"auth","token":...,"lastEventId":...}`; until then the
 * socket hears nothing. After it, the server sends what the account missed since `lastEventId` (as far as the
 * stream still holds), then `{"type":"ready"}`, then every new event as `{"type":"event",...}`. A ready with
 * `"gap":true` says that older events may be missing from the replay, so what the app shows may be out of date.
 *
 * The app never says which events it wants: they are the account's own, by the token.
 */
@Component
class WebClientSocketHandler(
  private val verifier: WebClientTokenVerifier,
  private val sessions: LiveSessions,
  private val appPresence: AppPresenceBeat,
  private val events: ValkeyStreamReader<ZoneEvent>,
  private val metrics: LiveMetrics,
  private val clock: Clock = Clock.systemUTC(),
) : TextWebSocketHandler() {

  private data class Hello(val type: String, val token: String?, val lastEventId: String?)

  data class Ready(val type: String = "ready", val lastEventId: String, val gap: Boolean)

  data class EventFrame(val type: String = "event", val event: LiveEvent)

  private val mapper = jacksonObjectMapper()

  /** Sockets that have not said yet whose they are, and since when. Anybody can open one. */
  private val silentSince = ConcurrentHashMap<WebSocketSession, Instant>()

  override fun afterConnectionEstablished(socket: WebSocketSession) {
    silentSince[socket] = clock.instant()
  }

  override fun handleTextMessage(socket: WebSocketSession, message: TextMessage) {
    if (socket.attributes[ACCOUNT] != null) {
      // Nothing is read after the hello; the socket only carries the server's events.
      return
    }

    silentSince.remove(socket)
    val hello = try {
      mapper.readValue<Hello>(message.payload)
    } catch (_: Exception) {
      null
    }
    val verified = hello?.takeIf { it.type == "auth" }?.token?.let { verifier.verify(it) }
    if (verified == null) {
      metrics.socketAuth(LiveMetrics.SocketAuth.UNAUTHORIZED)
      socket.close(UNAUTHORIZED)
      return
    }

    metrics.socketAuth(LiveMetrics.SocketAuth.OK)
    socket.attributes[ACCOUNT] = verified.accountId
    val outbox = sessions.add(verified.accountId, socket, verified.issuedAt, verified.expiresAt)
    appPresence.opened(verified.accountId)

    var isGap = false
    hello.lastEventId?.let { last ->
      val missed = events.since(last, verified.accountId, MAX_REPLAYED)
      isGap = missed.size == MAX_REPLAYED || events.hasDroppedAfter(last)
      metrics.replayed(missed.size)
      missed.forEach { sessions.send(outbox, EventFrame(event = LiveEvent.of(it))) }
    }
    sessions.send(outbox, Ready(lastEventId = events.newestId(), gap = isGap))
  }

  @Scheduled(fixedDelay = SILENT_CHECK_MILLIS)
  fun closeSilent() {
    val latest = clock.instant().minus(HELLO_WITHIN)
    for (socket in silentSince.filterValues { it.isBefore(latest) }.keys) {
      silentSince.remove(socket)
      metrics.socketAuth(LiveMetrics.SocketAuth.UNAUTHORIZED)
      socket.close(UNAUTHORIZED)
    }
  }

  override fun afterConnectionClosed(socket: WebSocketSession, status: CloseStatus) {
    silentSince.remove(socket)
    (socket.attributes[ACCOUNT] as? Long)?.let { sessions.remove(it, socket) }
  }

  private companion object {
    const val ACCOUNT = "accountId"
    const val SILENT_CHECK_MILLIS = 5_000L
    const val MAX_REPLAYED = 500
    val HELLO_WITHIN: Duration = Duration.ofSeconds(10)
    val UNAUTHORIZED = CloseStatus(4000, "unauthorized")
  }
}
