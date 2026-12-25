package net.bestia.zone.message

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.persistence.CommitCounter
import net.bestia.zone.persistence.RepeatedMessages
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.ObjectProvider
import org.springframework.dao.CannotAcquireLockException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AccountInboxTest {

  private val world = testWorld()
  private val terminator = mockk<ConnectionTerminator>(relaxed = true)
  private val connections = mockk<ObjectProvider<ConnectionTerminator>>().also { every { it.ifAvailable } returns terminator }
  private val backlog = AccountBacklog()
  private val attempts = RepeatedMessages(CommitCounter())
  private val sut =
    AccountInbox(world, TickOutbox(mockk(relaxed = true)), connections, backlog = backlog, attempts = attempts)

  @AfterEach
  fun shutDown() {
    sut.shutdown()
  }

  /** Stands in for the tick thread: tick-lane work only runs when the world ticks. */
  private fun tickUntilDone(vararg futures: java.util.concurrent.CompletableFuture<Unit>) {
    val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
    while (futures.any { !it.isDone } && System.nanoTime() < deadline) {
      world.tick(0f)
      Thread.sleep(1)
    }
  }

  @Test
  fun `one account's work runs in order across both lanes`() {
    val order = CopyOnWriteArrayList<String>()

    val a = sut.onTick(1L) { order.add("tick 1") }
    val b = sut.onIo(1L) { order.add("io") }
    val c = sut.onTick(1L) { order.add("tick 2") }
    tickUntilDone(a, b, c)

    assertEquals(listOf("tick 1", "io", "tick 2"), order)
  }

  @Test
  fun `a blocked IO task of one account does not hold up another account`() {
    val release = CountDownLatch(1)
    sut.onIo(1L) { release.await() }

    val other = sut.onIo(2L) { }

    other.get(2, TimeUnit.SECONDS)
    release.countDown()
  }

  @Test
  fun `a message that lost a lock race is handled again and keeps the connection`() {
    var runs = 0

    sut.onIo(1L) { if (runs++ == 0) throw CannotAcquireLockException("deadlock") }.get(2, TimeUnit.SECONDS)

    assertEquals(2, runs)
    verify(exactly = 0) { terminator.disconnect(any(), any()) }
  }

  @Test
  fun `a full inbox closes the connection`() {
    val release = CountDownLatch(1)
    sut.onIo(1L) { release.await() }

    repeat(AccountInbox.CAPACITY + 1) { sut.onIo(1L) { } }

    verify { terminator.disconnect(1L, "INBOX_OVERFLOW") }
    assertEquals(1L, sut.overflowCount)
    release.countDown()
  }

  /** A logout that got lost would leave the account logged in, and it could select no master any more. */
  @Test
  fun `a session change is taken by a full inbox and runs after what waits there`() {
    val release = CountDownLatch(1)
    val order = CopyOnWriteArrayList<String>()
    sut.onIo(1L) { release.await() }
    repeat(AccountInbox.CAPACITY) { sut.onIo(1L) { order.add("message") } }

    val loggedOut = sut.onSessionChange(1L) { order.add("logout") }
    val loggedIn = sut.onSessionChange(1L) { order.add("login") }
    release.countDown()
    loggedIn.get(5, TimeUnit.SECONDS)

    assertTrue(loggedOut.isDone && !loggedOut.isCompletedExceptionally)
    assertEquals(List(AccountInbox.CAPACITY) { "message" } + listOf("logout", "login"), order)
    verify(exactly = 0) { terminator.disconnect(any(), any()) }
  }

  @Test
  fun `slow work of many accounts holds up nobody's ordinary messages`() {
    val release = CountDownLatch(1)
    (100L until 120L).forEach { account -> sut.onSlowIo(account) { release.await() } }

    val ordinary = sut.onIo(1L) { }

    ordinary.get(2, TimeUnit.SECONDS)
    release.countDown()
  }

  @Test
  fun `an account's slow work keeps its place among its other messages`() {
    val order = CopyOnWriteArrayList<String>()

    val done = listOf(
      sut.onSlowIo(1L) { Thread.sleep(50); order.add("select") },
      sut.onIo(1L) { order.add("chat") },
      sut.onSlowIo(1L) { order.add("self") },
    )
    done.last().get(5, TimeUnit.SECONDS)

    assertEquals(listOf("select", "chat", "self"), order)
  }

  @Test
  fun `an account with too many unfinished jobs waits, and others do not`() {
    val jobs = CopyOnWriteArrayList<Long>()
    sut.onIo(1L) { repeat(AccountBacklog.LIMIT) { jobs.add(backlog.jobQueued()!!) } }.get(2, TimeUnit.SECONDS)

    val held = sut.onIo(1L) { }
    sut.onIo(2L) { }.get(2, TimeUnit.SECONDS)
    assertFalse(held.isDone)

    backlog.jobDone(jobs.first())
    held.get(2, TimeUnit.SECONDS)
  }

  @Test
  fun `waiting messages are counted until they start`() {
    val release = CountDownLatch(1)
    sut.onIo(1L) { release.await() }
    val last = (1..3).map { sut.onIo(1L) { } }.last()

    assertEquals(3, sut.pendingMessages)

    release.countDown()
    last.get(2, TimeUnit.SECONDS)
    assertEquals(0, sut.pendingMessages)
  }

  @Test
  fun `a failing task closes the connection and the next task still runs`() {
    sut.onIo(1L) { error("boom") }
    val next = sut.onIo(1L) { }

    next.get(2, TimeUnit.SECONDS)

    verify { terminator.disconnect(1L, match { it.startsWith("INTERNAL_SERVER_ERROR:") }) }
    assertTrue(next.isDone)
  }
}
