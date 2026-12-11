package net.bestia.zone.cluster.persistence

import net.bestia.zone.cluster.ClusterNodeStore.RunningNode
import net.bestia.zone.cluster.NodeEndpoints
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

    assertTrue(store.insert(INSERTED, NodeEndpoints("host:1", link = null)))
    assertFalse(store.insert(INSERTED, NodeEndpoints("host:2", link = null)))

    val row = assertNotNull(store.find(INSERTED))
    assertEquals(1, row.incarnation)
    assertFalse(row.stopped)
  }

  @Test
  fun `a heartbeat counts up for the owning start only`() {
    store.insert(BEATING, NodeEndpoints("host:1", link = null))

    assertTrue(store.beat(BEATING, incarnation = 1))
    assertFalse(store.beat(BEATING, incarnation = 2))

    assertEquals(1, store.find(BEATING)?.beat)
  }

  @Test
  fun `a row is taken over only as it was last read`() {
    store.insert(TAKEN, NodeEndpoints("host:1", link = null))
    val seen = assertNotNull(store.find(TAKEN))
    store.beat(TAKEN, incarnation = 1)

    assertFalse(store.takeOver(seen, NodeEndpoints("host:2", link = null)), "the row beat after it was read")

    val still = assertNotNull(store.find(TAKEN))
    assertTrue(store.takeOver(still, NodeEndpoints("host:2", link = null)))
    assertEquals(2, store.find(TAKEN)?.incarnation)
    assertEquals(0, store.find(TAKEN)?.beat)
  }

  @Test
  fun `only the owning start marks a node stopped`() {
    store.insert(STOPPING, NodeEndpoints("host:1", link = null))

    store.markStopped(STOPPING, incarnation = 2)
    assertFalse(assertNotNull(store.find(STOPPING)).stopped)

    store.markStopped(STOPPING, incarnation = 1)
    assertTrue(assertNotNull(store.find(STOPPING)).stopped)
  }

  @Test
  fun `a running node is listed with its link address until it stops`() {
    store.insert(LINKED, NodeEndpoints("host:1", link = "host:9"))
    val seen = assertNotNull(store.find(LINKED))
    store.takeOver(seen, NodeEndpoints("host:1", link = "host:10"))

    assertEquals(RunningNode(LINKED, incarnation = 2, "host:10"), store.running().single { it.nodeId == LINKED })

    store.markStopped(LINKED, incarnation = 2)
    assertTrue(store.running().none { it.nodeId == LINKED })
  }

  private companion object {
    const val LINKED = 205
    const val INSERTED = 201
    const val BEATING = 202
    const val TAKEN = 203
    const val STOPPING = 204
  }
}
