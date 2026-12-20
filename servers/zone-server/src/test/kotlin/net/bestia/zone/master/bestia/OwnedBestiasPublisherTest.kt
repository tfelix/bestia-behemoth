package net.bestia.zone.master.bestia

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.cluster.link.NodeLink
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.session.PlayersElsewhere
import org.junit.jupiter.api.Test
import java.nio.ByteBuffer

class OwnedBestiasPublisherTest {

  private val link = mockk<NodeLink>(relaxed = true)
  private var playsOn: Int? = null
  private val elsewhere = mockk<PlayersElsewhere> { every { nodeOf(ACCOUNT) } answers { playsOn } }
  private val publisher = OwnedBestiasPublisher(ConnectionInfoService(), mockk(), mockk(), mockk(), elsewhere, link)

  @Test
  fun `the node a player plays on is asked to send the list`() {
    playsOn = 4

    publisher.publish(ACCOUNT)

    verify { link.send(4, LinkTopic.OWNED_BESTIAS_CHANGED, ByteBuffer.allocate(8).putLong(ACCOUNT).array()) }
  }

  @Test
  fun `nobody is asked for a player that is offline`() {
    publisher.publish(ACCOUNT)

    verify(exactly = 0) { link.send(any(), any(), any()) }
  }

  private companion object {
    const val ACCOUNT = 7L
  }
}
