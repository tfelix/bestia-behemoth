package net.bestia.zone.cluster.relay

import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import net.bestia.bnet.proto.EnvelopeProto.Envelope
import net.bestia.zone.cluster.link.LinkPeer
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.cluster.link.NodeLink
import net.bestia.zone.cluster.watch.RemoteWatchers
import net.bestia.zone.message.ClientSockets
import net.bestia.zone.message.SMSG
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RoutingOutMessageHandlerTest {

  private val local = mockk<ClientSockets>(relaxed = true)
  private val link = mockk<NodeLink> { every { send(any(), any(), any()) } returns true }
  private val remote = RemoteSessions()
  private val watchers = mockk<RemoteWatchers> {
    every { isEmpty } returns true
    every { nodeOf(any()) } returns null
  }
  private val routing = RoutingOutMessageHandler(local, remote, link, watchers)

  private val envelope = Envelope.newBuilder().build()
  private val message = mockk<SMSG> { every { toBnetEnvelope() } returns envelope }

  @Test
  fun `an account connected here is sent to directly`() {
    routing.sendMessage(HERE, message)

    verify { local.sendMessage(HERE, message) }
    verify(exactly = 0) { link.send(any(), any(), any()) }
  }

  @Test
  fun `an account connected elsewhere is sent to through its gateway`() {
    remote.connected(AWAY, LinkPeer(GATEWAY, 1))
    val sent = slot<ByteArray>()
    every { link.send(GATEWAY, LinkTopic.CLIENT_OUT, capture(sent)) } returns true

    routing.sendMessages(AWAY, listOf(message, message))

    val relayed = RelayCodec.toClients(sent.captured)
    assertContentEquals(longArrayOf(AWAY), relayed.accountIds)
    assertEquals(2, relayed.envelopes.size)
    verify(exactly = 0) { local.sendMessages(any(), any()) }
  }

  @Test
  fun `an account that only looks into this node's chunks is sent to through the node it plays on`() {
    every { watchers.isEmpty } returns false
    every { watchers.nodeOf(FAR) } returns SIM
    every { local.isConnected(FAR) } returns false
    val sent = slot<ByteArray>()
    every { link.send(SIM, LinkTopic.CHUNK_VIEW_OUT, capture(sent)) } returns true

    routing.broadcast(listOf(HERE, FAR), message)

    assertContentEquals(longArrayOf(FAR), RelayCodec.toClients(sent.captured).accountIds)
    verify { local.broadcast(listOf(HERE), message) }
  }

  @Test
  fun `what another node shows this node's players is passed on to their sockets and gateways`() {
    remote.connected(AWAY, LinkPeer(GATEWAY, 1))
    val sent = slot<ByteArray>()
    every { link.send(GATEWAY, LinkTopic.CLIENT_OUT, capture(sent)) } returns true
    val shown = byteArrayOf(1, 2, 3)

    routing.passOn(RelayMessage.ToClients(longArrayOf(HERE, AWAY), listOf(shown), skipBusy = false))

    verify { local.writeEncoded(listOf(HERE), shown, false) }
    assertContentEquals(longArrayOf(AWAY), RelayCodec.toClients(sent.captured).accountIds)
  }

  @Test
  fun `a broadcast is encoded once and sent once per gateway`() {
    remote.connected(AWAY, LinkPeer(GATEWAY, 1))
    remote.connected(AWAY_TOO, LinkPeer(GATEWAY, 1))
    remote.connected(FAR, LinkPeer(OTHER_GATEWAY, 1))

    routing.broadcast(listOf(HERE, AWAY, AWAY_TOO, FAR), message)

    verify(exactly = 1) { message.toBnetEnvelope() }
    verify(exactly = 1) { link.send(GATEWAY, LinkTopic.CLIENT_OUT, any()) }
    verify(exactly = 1) { link.send(OTHER_GATEWAY, LinkTopic.CLIENT_OUT, any()) }
    verify { local.broadcast(listOf(HERE), message) }
  }

  @Test
  fun `a remote account counts as connected and is closed through its gateway`() {
    every { local.isConnected(any()) } returns false
    every { local.connectedAccountIds } returns setOf(HERE)
    remote.connected(AWAY, LinkPeer(GATEWAY, 1))

    assertTrue(routing.isConnected(AWAY))
    assertFalse(routing.isConnected(FAR))
    assertEquals(setOf(HERE, AWAY), routing.connectedAccountIds)

    assertTrue(routing.disconnect(AWAY, "KICKED"))
    verify { link.send(GATEWAY, LinkTopic.CLIENT_CLOSE, any()) }
    verify(exactly = 0) { local.disconnect(any(), any()) }
  }

  @Test
  fun `the gateway writes only for accounts that play on the sender`() {
    val routes = GatewayRoutes()
    routes.route(AWAY, simNodeId = SIM)
    routes.route(FAR, simNodeId = OTHER_SIM)
    val receiver = ClientOutReceiver(routes, local)
    val payload = RelayCodec.encode(RelayMessage.ToClients(longArrayOf(AWAY, FAR, HERE), listOf(byteArrayOf(1)), skipBusy = false))

    receiver.receive(LinkPeer(SIM, 1), payload)

    verify { local.writeEncoded(listOf(AWAY), any(), false) }
  }

  private companion object {
    const val HERE = 1L
    const val AWAY = 2L
    const val AWAY_TOO = 3L
    const val FAR = 4L
    const val GATEWAY = 22
    const val OTHER_GATEWAY = 23
    const val SIM = 21
    const val OTHER_SIM = 24
  }
}
