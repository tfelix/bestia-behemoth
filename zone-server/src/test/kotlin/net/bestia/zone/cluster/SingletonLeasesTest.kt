package net.bestia.zone.cluster

import net.bestia.zone.config.ZoneConfig
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SingletonLeasesTest {

  private val config = ClusterConfig()
  private val store = OneDatabase()
  private var now = 0L

  private fun node(nodeId: Int): SingletonLeases {
    val zone = ZoneConfig(bestiaBaseSlotCount = 1, bestiaMaxSlotCount = 1, jwtAuthSecretKey = "secret", shardId = nodeId)
    val registration = NodeRegistration(NoNodeRows(), zone, config, pause = {}).also { it.claim() }

    return SingletonLeases(store, registration, zone, config, nanoTime = { now })
  }

  private fun pass(time: Duration) {
    now += time.toNanos()
  }

  /** Leases as the database keeps them, on the test's clock. */
  private inner class OneDatabase : LeaseStore {
    var isReachable = true
    val givenUp = ArrayList<String>()
    private val holders = HashMap<String, Pair<Int, Long>>()

    override fun renewOrTake(name: String, nodeId: Int, incarnation: Long, length: Duration): Long? {
      check(isReachable) { "database away" }
      val holder = holders[name]
      if (holder != null && holder.first != nodeId && holder.second > now) return null

      holders[name] = nodeId to now + length.toNanos()
      return 1
    }

    override fun giveUp(name: String, nodeId: Int, incarnation: Long) {
      givenUp.add(name)
      holders.remove(name)
    }
  }

  private class NoNodeRows : ClusterNodeStore {
    override fun find(nodeId: Int): ClusterNodeStore.NodeRow? {
      return null
    }

    override fun insert(nodeId: Int, endpoints: NodeEndpoints): Boolean {
      return true
    }

    override fun takeOver(seen: ClusterNodeStore.NodeRow, endpoints: NodeEndpoints): Boolean {
      return true
    }

    override fun beat(nodeId: Int, incarnation: Long): Boolean {
      return true
    }

    override fun markStopped(nodeId: Int, incarnation: Long) = Unit

    override fun running(): List<ClusterNodeStore.RunningNode> {
      return emptyList()
    }
  }

  @Test
  fun `a lease is held from the first renewal after a job asked for it`() {
    val node = node(1)

    assertFalse(node.holds(JOB), "nobody asked the database yet")
    node.renewAll()

    assertTrue(node.holds(JOB))
  }

  @Test
  fun `only one of two nodes holds a lease`() {
    val first = node(1)
    val second = node(2)
    first.holds(JOB)
    second.holds(JOB)

    first.renewAll()
    second.renewAll()

    assertTrue(first.holds(JOB))
    assertFalse(second.holds(JOB))
  }

  @Test
  fun `a holder that cannot renew lets go before another node may take the lease`() {
    val first = node(1)
    val second = node(2)
    first.holds(JOB)
    second.holds(JOB)
    first.renewAll()

    store.isReachable = false
    pass(config.leaseTrusted)
    runCatching { first.renewAll() }
    assertFalse(first.holds(JOB), "the holder trusts its lease no longer")

    store.isReachable = true
    second.renewAll()
    assertFalse(second.holds(JOB), "the database still keeps it for the first node")

    pass(config.leaseLength - config.leaseTrusted)
    second.renewAll()
    assertTrue(second.holds(JOB))
  }

  @Test
  fun `a node that shuts down gives its leases up`() {
    val first = node(1)
    val second = node(2)
    first.holds(JOB)
    second.holds(JOB)
    first.renewAll()

    first.giveUpAll()
    second.renewAll()

    assertEquals(listOf(JOB), store.givenUp)
    assertFalse(first.holds(JOB))
    assertTrue(second.holds(JOB))
  }

  @Test
  fun `one zone without a node registration holds every lease`() {
    val zone = ZoneConfig(bestiaBaseSlotCount = 1, bestiaMaxSlotCount = 1, jwtAuthSecretKey = "secret", shardId = 1)
    val alone = ClusterConfig(nodeRegistration = false)
    val leases = SingletonLeases(store, NodeRegistration(NoNodeRows(), zone, alone), zone, alone)

    assertTrue(leases.holds(JOB))
  }

  private companion object {
    const val JOB = "housekeeping"
  }
}
