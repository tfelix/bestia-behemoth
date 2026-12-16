package net.bestia.zone.cluster.relay

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.cluster.link.NodeLink
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MovingSessionsTest {

  private val link = mockk<NodeLink> {
    every { send(any(), any(), any()) } returns true
  }
  private val moving = MovingSessions(link)

  private val account = 7L
  private val newNode = 32

  @Test
  fun `a session that is here leaves its messages to this node`() {
    assertFalse(moving.isOnTheMove(account))
    assertFalse(moving.take(account, byteArrayOf(1)))
  }

  @Test
  fun `what is sent during the change goes to the new node once the session is there`() {
    moving.leaves(account)

    assertTrue(moving.take(account, byteArrayOf(1)))
    verify(exactly = 0) { link.send(any(), any(), any()) }

    moving.arrivedOn(account, newNode)

    verify(exactly = 1) { link.send(newNode, LinkTopic.CLIENT_IN, any()) }
  }

  @Test
  fun `a gateway that was not told yet still reaches the new node through the old one`() {
    moving.leaves(account)
    moving.arrivedOn(account, newNode)

    assertTrue(moving.take(account, byteArrayOf(2)))

    verify(exactly = 1) { link.send(newNode, LinkTopic.CLIENT_IN, any()) }
  }

  @Test
  fun `a session that comes back gets what was kept, and its messages are this node's again`() {
    moving.leaves(account)
    moving.take(account, byteArrayOf(3))

    val kept = moving.cameBack(account)

    assertEquals(1, kept.size)
    assertContentEquals(byteArrayOf(3), kept.single())
    assertFalse(moving.take(account, byteArrayOf(4)))
    verify(exactly = 0) { link.send(any(), any(), any()) }
  }

  @Test
  fun `the new node takes late messages from the old node only`() {
    moving.arrivesFrom(account, nodeId = 31)

    assertTrue(moving.cameFrom(account, 31))
    assertFalse(moving.cameFrom(account, 33))
  }
}
