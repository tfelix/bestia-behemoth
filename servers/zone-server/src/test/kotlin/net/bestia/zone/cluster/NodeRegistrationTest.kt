package net.bestia.zone.cluster

import io.mockk.every
import io.mockk.mockk
import net.bestia.zone.cluster.ClusterNodeStore.NodeRow
import net.bestia.zone.cluster.ClusterNodeStore.RunningNode
import net.bestia.zone.cluster.link.LinkConfig
import net.bestia.zone.config.ZoneConfig
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NodeRegistrationTest {

  private val store = RowsInMemory()
  private var duringTheWatch: () -> Unit = {}

  private var firstLook: FirstLookAtNode? = null
  private val watched = mutableListOf<Duration>()
  private var now = 0L

  private fun node(config: ClusterConfig = ClusterConfig()): NodeRegistration {
    val zone = ZoneConfig(bestiaBaseSlotCount = 1, bestiaMaxSlotCount = 1, jwtAuthSecretKey = "secret", shardId = NODE)

    return NodeRegistration(
      store, zone, config,
      pause = {
        watched += it
        duringTheWatch()
      },
      firstLook = firstLook,
      nanoTime = { now },
    )
  }

  private class RowsInMemory : ClusterNodeStore {
    val rows = HashMap<Int, NodeRow>()
    val linkEndpoints = HashMap<Int, String?>()

    override fun running(): List<RunningNode> {
      return rows.values.filter { !it.stopped }.map { RunningNode(it.nodeId, it.incarnation, linkEndpoints[it.nodeId]) }
    }

    override fun find(nodeId: Int): NodeRow? {
      return rows[nodeId]
    }

    override fun insert(nodeId: Int, endpoints: NodeCard): Boolean {
      linkEndpoints[nodeId] = endpoints.link
      return rows.putIfAbsent(nodeId, NodeRow(nodeId, incarnation = 1, beat = 0, stopped = false)) == null
    }

    override fun takeOver(seen: NodeRow, endpoints: NodeCard): Boolean {
      if (rows[seen.nodeId] != seen) return false
      linkEndpoints[seen.nodeId] = endpoints.link
      rows[seen.nodeId] = NodeRow(seen.nodeId, seen.incarnation + 1, beat = 0, stopped = false)
      return true
    }

    override fun beat(nodeId: Int, incarnation: Long): Boolean {
      val row = rows[nodeId]?.takeIf { it.incarnation == incarnation } ?: return false
      rows[nodeId] = row.copy(beat = row.beat + 1)
      return true
    }

    override fun markStopped(nodeId: Int, incarnation: Long) {
      rows.computeIfPresent(nodeId) { _, row -> if (row.incarnation == incarnation) row.copy(stopped = true) else row }
    }
  }

  @Test
  fun `the first start of a node id registers it`() {
    val first = node()

    first.claim()

    assertEquals(1, first.incarnation)
  }

  @Test
  fun `a node writes its link address with every start`() {
    node(ClusterConfig(link = LinkConfig(endpoint = "host:9"))).also { it.claim() }.release()
    assertEquals("host:9", store.linkEndpoints[NODE])

    node().claim()

    assertEquals(null, store.linkEndpoints[NODE], "this start runs alone")
  }

  @Test
  fun `a node that shut down in order starts again at once with the next start number`() {
    val first = node().also { it.claim() }
    first.release()
    duringTheWatch = { error("an orderly shutdown needs no watch") }

    val second = node().also { it.claim() }

    assertEquals(2, second.incarnation)
  }

  @Test
  fun `a second node with the id of a live one refuses to start`() {
    val live = node().also { it.claim() }
    duringTheWatch = { live.heartbeat() }

    assertFailsWith<NodeIdInUseException> { node().claim() }
  }

  @Test
  fun `a crashed node's id is taken once its heartbeat is seen to stand still`() {
    node().claim()

    val restarted = node().also { it.claim() }

    assertEquals(2, restarted.incarnation)
  }

  @Test
  fun `a row that stood still since the first look long enough needs no watch`() {
    node().claim()
    lookAtRowNow()
    now += Duration.ofSeconds(6).toNanos()

    val restarted = node().also { it.claim() }

    assertEquals(2, restarted.incarnation)
    assertEquals(emptyList(), watched)
  }

  @Test
  fun `a first look shortly before the claim shortens the watch`() {
    node().claim()
    lookAtRowNow()
    now += Duration.ofSeconds(4).toNanos()

    node().claim()

    assertEquals(listOf(Duration.ofSeconds(2)), watched)
  }

  @Test
  fun `a heartbeat since the first look starts the whole watch anew`() {
    val live = node().also { it.claim() }
    lookAtRowNow()
    now += Duration.ofSeconds(60).toNanos()
    live.heartbeat()
    duringTheWatch = { live.heartbeat() }

    assertFailsWith<NodeIdInUseException> { node().claim() }

    assertEquals(listOf(ClusterConfig().takeoverObservation), watched)
  }

  private fun lookAtRowNow() {
    val sighting = FirstLookAtNode.Sighting(store.rows.getValue(NODE), now)
    firstLook = mockk { every { this@mockk.sighting } returns sighting }
  }

  @Test
  fun `a node whose id was taken by a later start learns it from its next heartbeat`() {
    val old = node().also { it.claim() }
    node().claim()

    old.heartbeat()

    assertTrue(old.isSuperseded)
    old.release()
    assertFalse(store.rows.getValue(NODE).stopped, "the old process must not mark the new one stopped")
  }

  @Test
  fun `the watch must span two heartbeats`() {
    assertFailsWith<IllegalArgumentException> {
      ClusterConfig(heartbeatInterval = Duration.ofSeconds(2), takeoverObservation = Duration.ofSeconds(3))
    }
  }

  private companion object {
    const val NODE = 7
  }
}
