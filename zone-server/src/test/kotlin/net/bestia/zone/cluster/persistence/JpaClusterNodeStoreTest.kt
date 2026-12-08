package net.bestia.zone.cluster.persistence

import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.ActiveProfiles
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@SpringBootTest
@ActiveProfiles("no-socket", "test")
class JpaClusterNodeStoreTest {

  @Autowired
  private lateinit var store: JpaClusterNodeStore

  @Test
  fun `a node row is inserted once`() {
    assertNull(store.find(INSERTED))

    assertTrue(store.insert(INSERTED, "host:1"))
    assertFalse(store.insert(INSERTED, "host:2"))

    val row = assertNotNull(store.find(INSERTED))
    assertEquals(1, row.incarnation)
    assertFalse(row.stopped)
  }

  @Test
  fun `a heartbeat counts up for the owning start only`() {
    store.insert(BEATING, "host:1")

    assertTrue(store.beat(BEATING, incarnation = 1))
    assertFalse(store.beat(BEATING, incarnation = 2))

    assertEquals(1, store.find(BEATING)?.beat)
  }

  @Test
  fun `a row is taken over only as it was last read`() {
    store.insert(TAKEN, "host:1")
    val seen = assertNotNull(store.find(TAKEN))
    store.beat(TAKEN, incarnation = 1)

    assertFalse(store.takeOver(seen, "host:2"), "the row beat after it was read")

    val still = assertNotNull(store.find(TAKEN))
    assertTrue(store.takeOver(still, "host:2"))
    assertEquals(2, store.find(TAKEN)?.incarnation)
    assertEquals(0, store.find(TAKEN)?.beat)
  }

  @Test
  fun `only the owning start marks a node stopped`() {
    store.insert(STOPPING, "host:1")

    store.markStopped(STOPPING, incarnation = 2)
    assertFalse(assertNotNull(store.find(STOPPING)).stopped)

    store.markStopped(STOPPING, incarnation = 1)
    assertTrue(assertNotNull(store.find(STOPPING)).stopped)
  }

  private companion object {
    const val INSERTED = 201
    const val BEATING = 202
    const val TAKEN = 203
    const val STOPPING = 204
  }
}
