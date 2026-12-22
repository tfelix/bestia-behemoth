package net.bestia.zone.socket

import net.bestia.zone.session.LocalClientInbound
import io.netty.channel.ChannelHandlerContext
import io.netty.channel.ChannelOutboundHandlerAdapter
import io.netty.channel.ChannelPromise
import io.netty.channel.embedded.EmbeddedChannel
import net.bestia.account.Authority
import net.bestia.protocol.AuthenticationProto
import net.bestia.protocol.EnvelopeProto
import net.bestia.protocol.PingOuterClass
import net.bestia.zone.session.AccountDisconnectedEvent
import net.bestia.zone.session.AuthenticationProcessor
import net.bestia.zone.session.HttpTicketService
import net.bestia.zone.ecs.core.World
import net.bestia.zone.message.AccountTaskExecutor
import net.bestia.zone.message.MessageEnvelopeReceivedEvent
import net.bestia.zone.util.AccountId
import org.junit.jupiter.api.Test
import java.util.concurrent.CompletableFuture
import org.springframework.context.ApplicationEventPublisher
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * An account may only ever have one live connection, and the newest one wins.
 *
 * This matters because session state and the account's master entity in the world are keyed by account
 * id alone. Two sockets authenticated as the same account would both resolve to the same entity and
 * issue conflicting commands for it, and — since a player may be routed to any zone and can start a
 * second client whenever they like — that is a situation a player can trigger on purpose.
 *
 * Driven through [ClientMessageHandler] on [EmbeddedChannel]s rather than real sockets: the whole point
 * is the *ordering* of registry mutation against the connect/disconnect events, which real sockets would
 * only reproduce non-deterministically.
 */
class DualConnectionTakeoverTest {

  private val accountId = 42L
  private val tickets = HttpTicketService()
  private var inbox: AccountTaskExecutor = InlineAccountTasks

  /** Records events in order, which is most of what these tests assert about. */
  private class RecordingPublisher : ApplicationEventPublisher {
    val events = mutableListOf<Any>()

    override fun publishEvent(event: Any) {
      events.add(event)
    }

    inline fun <reified T> countOf() = events.filterIsInstance<T>().size
  }

  private fun contextFor(
    registry: ChannelRegistry,
    publisher: ApplicationEventPublisher
  ): ClientMessageHandlerContext {
    val readiness = ZoneReadinessService().apply { markReady() }

    return ClientMessageHandlerContext(
      inbound = LocalClientInbound(publisher, inbox, tickets),
      authProcessor = object : AuthenticationProcessor {
        override fun authenticate(msg: EnvelopeProto.Envelope) =
          AuthenticationProcessor.AuthenticationSuccess(accountId, setOf(Authority.MAP_MOVE))
      },
      socketConfig = SocketServerConfig("127.0.0.1", 0, 30L, emptyList()),
      channelRegistry = registry,
      zoneReadinessService = readiness,
      httpTicketService = tickets,
      version = "test"
    )
  }

  /** A client that stopped reading: nothing written to it ever leaves. */
  private class StalledOutbound : ChannelOutboundHandlerAdapter() {
    override fun write(ctx: ChannelHandlerContext, msg: Any, promise: ChannelPromise) {
    }
  }

  /** A connection that has completed the handshake, i.e. is registered and owns the account. */
  private fun connect(
    registry: ChannelRegistry,
    publisher: ApplicationEventPublisher,
    stalled: Boolean = false
  ): EmbeddedChannel {
    val handler = ClientMessageHandler(contextFor(registry, publisher))
    val channel = if (stalled) EmbeddedChannel(StalledOutbound(), handler) else EmbeddedChannel(handler)
    channel.writeInbound(authEnvelope())

    return channel
  }

  private fun ping(): EnvelopeProto.Envelope {
    return EnvelopeProto.Envelope.newBuilder().setPing(PingOuterClass.Ping.getDefaultInstance()).build()
  }

  private fun authEnvelope(): EnvelopeProto.Envelope = EnvelopeProto.Envelope.newBuilder()
    .setAuthentication(
      AuthenticationProto.Authentication.newBuilder()
        .setToken("irrelevant-the-processor-is-faked")
        .setProtocolVersion(AuthenticationProto.ProtocolVersion.PROTOCOL_VERSION_CURRENT.number)
    )
    .build()

  /** Drains a channel's outbound queue looking for the disconnect notice. */
  private fun disconnectReasonOf(channel: EmbeddedChannel): String? {
    while (true) {
      val out = channel.readOutbound<EnvelopeProto.Envelope>() ?: return null
      if (out.hasDisconnected()) {
        return out.disconnected.reason
      }
    }
  }

  @Test
  fun `a second connection for the same account takes the account over and terminates the first`() {
    val registry = ChannelRegistry(SocketServerConfig("127.0.0.1", 0, 30L, emptyList()))
    val publisher = RecordingPublisher()

    val first = connect(registry, publisher)
    assertSame(first, registry.getChannel(accountId), "the first connection should hold the account")

    val second = connect(registry, publisher)

    assertSame(
      second, registry.getChannel(accountId),
      "the newest connection must hold the account, so outbound traffic follows the client the player is using"
    )
    assertEquals(
      "OTHER_CONNECTION", disconnectReasonOf(first),
      "the displaced client must be told why it was dropped rather than seeing the socket just die"
    )
    assertFalse(first.isActive, "the displaced connection must actually be closed, not merely deregistered")
    assertTrue(second.isActive)
  }

  @Test
  fun `the displaced session is torn down before the new connection is announced`() {
    val registry = ChannelRegistry(SocketServerConfig("127.0.0.1", 0, 30L, emptyList()))
    val publisher = RecordingPublisher()

    connect(registry, publisher)
    connect(registry, publisher)

    // Ordering is the whole point: AccountEntityControlService reacts to the disconnect by deactivating
    // the session and despawning the master. If that landed after the second connect event it would tear
    // down the incoming session instead of the outgoing one.
    val kinds = publisher.events.map { it::class.simpleName }
    assertEquals(
      listOf("AccountConnectedEvent", "AccountDisconnectedEvent", "AccountConnectedEvent"),
      kinds,
      "the displaced connection must be torn down between the two connects"
    )
  }

  @Test
  fun `the displaced connection closing later neither unregisters nor disconnects the new one`() {
    val registry = ChannelRegistry(SocketServerConfig("127.0.0.1", 0, 30L, emptyList()))
    val publisher = RecordingPublisher()

    val first = connect(registry, publisher)
    val second = connect(registry, publisher)

    // The displaced channel's own channelInactive runs whenever its event loop gets round to it - long
    // after the takeover. Both the registration and the disconnect event are keyed by account id only,
    // so without ownership checks this is where the live connection would silently lose its channel.
    first.close().sync()

    assertSame(
      second, registry.getChannel(accountId),
      "the displaced connection closing must not clear the live connection's registration"
    )
    assertEquals(
      1, publisher.countOf<AccountDisconnectedEvent>(),
      "the displaced connection must not publish a second teardown for an account it no longer owns"
    )
  }

  /** The close waits for the notice to be written, and a client that stopped reading never lets it out. */
  @Test
  fun `a displaced connection whose client stopped reading is closed anyway`() {
    val registry = ChannelRegistry(SocketServerConfig("127.0.0.1", 0, 30L, emptyList()))
    val publisher = RecordingPublisher()
    val first = connect(registry, publisher, stalled = true)
    connect(registry, publisher)

    first.advanceTimeBy(3, TimeUnit.SECONDS)
    first.runScheduledPendingTasks()

    assertFalse(first.isOpen)
  }

  @Test
  fun `a displaced connection no longer acts for the account`() {
    val registry = ChannelRegistry(SocketServerConfig("127.0.0.1", 0, 30L, emptyList()))
    val publisher = RecordingPublisher()
    val first = connect(registry, publisher, stalled = true)
    connect(registry, publisher)

    first.writeInbound(ping())

    assertEquals(0, publisher.countOf<MessageEnvelopeReceivedEvent>())
  }

  /** The displaced connection's teardown waits for its turn, which comes long after the new client got its ticket. */
  @Test
  fun `the new connection gets a ticket of its own that the old one's late teardown leaves alone`() {
    val registry = ChannelRegistry(SocketServerConfig("127.0.0.1", 0, 30L, emptyList()))
    val publisher = RecordingPublisher()
    val late = LateTasks()
    inbox = late

    val before = ticketOf(connect(registry, publisher))
    val after = ticketOf(connect(registry, publisher))
    late.runAll()

    assertNotEquals(before, after)
    assertNull(tickets.accountFor(before), "the displaced client's requests must be refused")
    assertEquals(accountId, tickets.accountFor(after))
  }

  @Test
  fun `a closed connection's ticket is void at once`() {
    val channel = connect(ChannelRegistry(SocketServerConfig("127.0.0.1", 0, 30L, emptyList())), RecordingPublisher())
    val ticket = ticketOf(channel)

    channel.close().sync()

    assertNull(tickets.accountFor(ticket))
  }

  private fun ticketOf(channel: EmbeddedChannel): String {
    while (true) {
      val out = checkNotNull(channel.readOutbound<EnvelopeProto.Envelope>()) { "no login reply" }
      if (out.hasAuthenticationSuccess()) return out.authenticationSuccess.httpTicket
    }
  }

  private class LateTasks : AccountTaskExecutor {
    private val tasks = mutableListOf<() -> Unit>()

    override fun onTick(accountId: AccountId, task: World.() -> Unit): CompletableFuture<Unit> {
      error("connection events run on IO")
    }

    override fun onIo(accountId: AccountId, task: () -> Unit): CompletableFuture<Unit> {
      tasks.add(task)
      return CompletableFuture()
    }

    fun runAll() {
      tasks.forEach { it() }
    }
  }

  @Test
  fun `a normal disconnect still tears the account down`() {
    val registry = ChannelRegistry(SocketServerConfig("127.0.0.1", 0, 30L, emptyList()))
    val publisher = RecordingPublisher()

    val only = connect(registry, publisher)
    only.close().sync()

    assertNull(registry.getChannel(accountId), "a closed connection must not stay registered")
    assertEquals(
      1, publisher.countOf<AccountDisconnectedEvent>(),
      "the ownership check must not suppress the teardown of a connection that does own the account"
    )
  }
}
