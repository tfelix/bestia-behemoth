package net.bestia.zone.cluster.handoff

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.cluster.link.LinkPeer
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.session.ConnectionInfoService
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.util.concurrent.CompletableFuture
import kotlin.test.Test
import kotlin.test.assertEquals

class SessionArrivalsTest {

  private val world = testWorld()
  private val master = world.createEntity { add(it, Master(MASTER)) }
  private val sessions = ConnectionInfoService()
  private val played = mockk<PlayedSessions>(relaxed = true) {
    every { arrives(any(), any()) } returns true
    every { settle(any(), any()) } answers {
      sessions.activateSession(ACCOUNT, MASTER, master)
      CompletableFuture.completedFuture(Unit)
    }
    every { abandon(ACCOUNT) } answers {
      sessions.removeSession(ACCOUNT)
      CompletableFuture.completedFuture(Unit)
    }
  }
  private val hooks = mockk<DrivenEntityHooks>(relaxed = true)
  private val from = mockk<LinkPeer> { every { nodeId } returns 31 }
  private val sut = SessionArrivals(world, played, sessions, hooks)

  @Test
  fun `a move that is asked for twice is set up once`() {
    val first = ask(MOVE)
    val second = ask(MOVE)

    assertEquals(SessionArrivals.TAKEN, first.join().single())
    assertEquals(SessionArrivals.TAKEN, second.join().single())
    verify(exactly = 1) { played.settle(any(), any()) }
  }

  @Test
  fun `a session its old node takes back ends here`() {
    ask(MOVE)

    sut.cancel(world, ACCOUNT, MOVE)

    assertEquals(false, sessions.hasActiveSession(ACCOUNT))
    verify { hooks.released(world, ACCOUNT, master) }
  }

  @Test
  fun `the cancel of an older move does not end the session`() {
    ask(MOVE)

    sut.cancel(world, ACCOUNT, MOVE - 1)

    assertEquals(true, sessions.hasActiveSession(ACCOUNT))
  }

  @Test
  fun `a move that was taken back before it arrived is refused`() {
    sut.cancel(world, ACCOUNT, MOVE)

    assertEquals(SessionArrivals.REFUSED, ask(MOVE).join().single())
    assertEquals(false, sessions.hasActiveSession(ACCOUNT))
  }

  private fun ask(moveId: Long): CompletableFuture<ByteArray> {
    val session = SessionImage(
      accountId = ACCOUNT, authorities = emptySet(), httpTicket = "", gatewayNodeId = 31, masterId = MASTER,
      masterEntityId = master, activeEntityId = master, owned = emptyList(), announced = emptyList(), sent = emptyList(),
      moveId = moveId,
    )
    val bytes = ByteArrayOutputStream()
    DataOutputStream(bytes).use(session::writeTo)

    val answer = sut.answer(from, bytes.toByteArray())
    // Asked, then set up: each is a step on the tick.
    repeat(2) { world.tick(0.05f) }

    return answer
  }

  private companion object {
    const val ACCOUNT = 7L
    const val MASTER = 3L
    const val MOVE = 42L
  }
}
