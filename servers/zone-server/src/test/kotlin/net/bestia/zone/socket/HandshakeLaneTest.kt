package net.bestia.zone.socket

import net.bestia.protocol.EnvelopeProto
import net.bestia.protocol.PingOuterClass
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import java.util.concurrent.CountDownLatch
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame

/** A login token check may wait for the bus. Everybody else on the same event loop must not wait with it. */
class HandshakeLaneTest {

  private val busAnswers = CountDownLatch(1)
  private val lane = HandshakeLane(threads = 1)
  private val client = ClientHandlerFixture(handshakes = lane, whileAuthenticating = { busAnswers.await() })

  @AfterEach
  fun tearDown() {
    busAnswers.countDown()
    lane.shutdown()
  }

  @Test
  fun `the event loop goes on while a token is checked`() {
    // Returns although nobody has answered yet. On the event loop it would hang here.
    client.authenticate()
    assertNull(client.registry.getChannel(ClientHandlerFixture.ACCOUNT_ID))

    busAnswers.countDown()

    await().untilAsserted {
      client.channel.runPendingTasks()
      assertSame(client.channel, client.registry.getChannel(ClientHandlerFixture.ACCOUNT_ID))
    }
  }

  @Test
  fun `a client that does not wait for its login is disconnected`() {
    client.authenticate()

    client.channel.writeInbound(
      EnvelopeProto.Envelope.newBuilder().setPing(PingOuterClass.Ping.getDefaultInstance()).build()
    )

    assertEquals("AUTH_FAILED", client.disconnectReason())
    assertFalse(client.channel.isActive)
  }
}
