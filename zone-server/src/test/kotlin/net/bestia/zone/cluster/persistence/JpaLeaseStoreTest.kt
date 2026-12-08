package net.bestia.zone.cluster.persistence

import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.ActiveProfiles
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertNull

@SpringBootTest
@ActiveProfiles("no-socket", "test")
class JpaLeaseStoreTest {

  @Autowired
  private lateinit var store: JpaLeaseStore

  @Test
  fun `the first node to ask holds a lease, and renewing keeps its epoch`() {
    assertEquals(1, store.renewOrTake("first-ask", nodeId = 1, incarnation = 1, LONG))
    assertEquals(1, store.renewOrTake("first-ask", nodeId = 1, incarnation = 1, LONG))
  }

  @Test
  fun `another node cannot take a lease that is held`() {
    store.renewOrTake("held", nodeId = 1, incarnation = 1, LONG)

    assertNull(store.renewOrTake("held", nodeId = 2, incarnation = 1, LONG))
  }

  @Test
  fun `a lease given up goes to the next node that asks, with the next epoch`() {
    store.renewOrTake("given-up", nodeId = 1, incarnation = 1, LONG)
    store.giveUp("given-up", nodeId = 1, incarnation = 1)
    Thread.sleep(CLOCK_STEP_MILLIS)

    assertEquals(2, store.renewOrTake("given-up", nodeId = 2, incarnation = 1, LONG))
  }

  @Test
  fun `a later start of the holding node takes its lease at once, an earlier start cannot take it back`() {
    store.renewOrTake("restarted", nodeId = 1, incarnation = 1, LONG)

    assertEquals(2, store.renewOrTake("restarted", nodeId = 1, incarnation = 2, LONG))
    assertNull(store.renewOrTake("restarted", nodeId = 1, incarnation = 1, LONG))
  }

  private companion object {
    val LONG: Duration = Duration.ofMinutes(5)

    /** `expires_at < now` is strict, so the database's clock must move on after a lease was given up. */
    const val CLOCK_STEP_MILLIS = 50L
  }
}
