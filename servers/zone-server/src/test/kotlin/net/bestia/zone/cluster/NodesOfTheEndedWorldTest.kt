package net.bestia.zone.cluster

import net.bestia.zone.cluster.ClusterNodeStore.NodeRow
import net.bestia.zone.cluster.ClusterNodeStore.RunningNode
import net.bestia.zone.config.ZoneConfig
import org.junit.jupiter.api.assertThrows
import kotlin.test.Test
import kotlin.test.assertEquals

class NodesOfTheEndedWorldTest {

  private val rows = HashMap<Int, NodeRow>()
  private val store = object : ClusterNodeStore {
    override fun running(): List<RunningNode> {
      return rows.values.filter { !it.stopped }.map { RunningNode(it.nodeId, it.incarnation, linkEndpoint = null) }
    }

    override fun find(nodeId: Int): NodeRow? {
      return rows[nodeId]
    }

    override fun insert(nodeId: Int, endpoints: NodeCard): Boolean {
      return false
    }

    override fun takeOver(seen: NodeRow, endpoints: NodeCard): Boolean {
      return false
    }

    override fun beat(nodeId: Int, incarnation: Long): Boolean {
      return false
    }

    override fun markStopped(nodeId: Int, incarnation: Long) {}
  }

  private var pauses = 0
  private var duringThePause: () -> Unit = {}

  private val gate = NodesOfTheEndedWorld(
    store,
    ZoneConfig(bestiaBaseSlotCount = 1, bestiaMaxSlotCount = 1, jwtAuthSecretKey = "secret", shardId = SELF),
    ClusterConfig(),
    pause = {
      pauses++
      duringThePause()
    },
  )

  @Test
  fun `a node alone does not wait`() {
    rows[SELF] = NodeRow(SELF, incarnation = 3, beat = 9, stopped = false)

    gate.awaitNoNodeRunsTheEndedWorld()

    assertEquals(0, pauses)
  }

  @Test
  fun `it waits while another node still beats, and goes on when that node has stopped`() {
    rows[OTHER] = NodeRow(OTHER, incarnation = 1, beat = 5, stopped = false)
    duringThePause = {
      val row = rows.getValue(OTHER)
      rows[OTHER] = if (pauses < 3) row.copy(beat = row.beat + 1) else row.copy(stopped = true)
    }

    gate.awaitNoNodeRunsTheEndedWorld()

    assertEquals(3, pauses)
  }

  @Test
  fun `a crashed node, whose row stands still, is not waited for`() {
    rows[OTHER] = NodeRow(OTHER, incarnation = 1, beat = 5, stopped = false)

    gate.awaitNoNodeRunsTheEndedWorld()

    assertEquals(1, pauses)
  }

  @Test
  fun `a node that started again is not waited for, because it loads the new world`() {
    rows[OTHER] = NodeRow(OTHER, incarnation = 1, beat = 5, stopped = false)
    duringThePause = { rows[OTHER] = NodeRow(OTHER, incarnation = 2, beat = pauses.toLong(), stopped = false) }

    gate.awaitNoNodeRunsTheEndedWorld()

    assertEquals(1, pauses)
  }

  @Test
  fun `the boot fails when a node never leaves the ended world`() {
    rows[OTHER] = NodeRow(OTHER, incarnation = 1, beat = 5, stopped = false)
    duringThePause = { rows[OTHER] = rows.getValue(OTHER).let { it.copy(beat = it.beat + 1) } }

    assertThrows<IllegalStateException> { gate.awaitNoNodeRunsTheEndedWorld() }
  }

  private companion object {
    const val SELF = 1
    const val OTHER = 2
  }
}
