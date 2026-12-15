package net.bestia.zone.cluster.harness

import net.bestia.zone.cluster.CellOwnerStore
import net.bestia.zone.cluster.CellTable
import net.bestia.zone.cluster.ClusterNodeStore
import net.bestia.zone.cluster.JobLeases
import net.bestia.zone.cluster.OwnedCells
import net.bestia.zone.geometry.UndividedGround
import net.bestia.zone.cluster.WorldCells
import net.bestia.zone.cluster.link.LinkPeer
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.ecs.core.EcsWorld
import net.bestia.zone.ecs.core.EntityIdGenerator
import net.bestia.zone.geometry.CellSet
import net.bestia.zone.world.WorldService
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.TestInstance
import java.time.Duration
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class TwoNodesTest {

  private lateinit var nodes: TwoNodes

  @BeforeAll
  fun start() {
    nodes = TwoNodes()
  }

  @AfterAll
  fun stop() {
    nodes.close()
  }

  @Test
  fun `both nodes are registered, each under its own id`() {
    val running = nodes.sim.bean<ClusterNodeStore>().running().map { it.nodeId }

    assertTrue(running.containsAll(listOf(TwoNodes.SIM_NODE_ID, TwoNodes.GATEWAY_NODE_ID)), "running: $running")
  }

  @Test
  fun `the nodes reach each other over the link`() {
    assertEquals(setOf(LinkPeer(TwoNodes.GATEWAY_NODE_ID, incarnation = 1)), nodes.sim.link.connectedPeers())

    val answer = nodes.gateway.link.call(TwoNodes.SIM_NODE_ID, LinkTopic.ECHO, byteArrayOf(7)).get(5, TimeUnit.SECONDS)

    assertContentEquals(byteArrayOf(7), answer)
  }

  @Test
  fun `both nodes stand on the same world, and only one simulates it`() {
    assertEquals(nodes.sim.bean<WorldService>().config, nodes.gateway.bean<WorldService>().config)
    assertEquals(CellSet.All, nodes.sim.bean<OwnedCells>().current())
    assertEquals(CellSet.Of(emptySet()), nodes.gateway.bean<OwnedCells>().current())
  }

  @Test
  fun `the cells under a town, a lair or a Stronghold's grounds move together`() {
    val groupOf = nodes.sim.bean<CellOwnerStore>().all().associate { it.cell to it.moveGroup }
    val grounds = nodes.sim.context.getBeansOfType(UndividedGround::class.java).values.flatMap { it.grounds() }

    assertTrue(grounds.isNotEmpty())
    for (ground in grounds) {
      val groups = nodes.sim.bean<WorldCells>().touching(ground).map { groupOf.getValue(it) }.toSet()
      assertEquals(1, groups.size, "$ground lies in the groups $groups")
    }
  }

  @Test
  fun `both nodes know the node that simulates as the owner of the cells`() {
    val cells = nodes.sim.bean<WorldCells>().count

    for (node in listOf(nodes.sim, nodes.gateway)) {
      val table = node.bean<CellTable>()
      assertEquals(setOf(TwoNodes.SIM_NODE_ID), table.owners())
      assertEquals(cells, table.cellsOf(TwoNodes.SIM_NODE_ID).size)
    }
  }

  @Test
  fun `the node that owns no ground raises nothing that is saved`() {
    val ofSim = nodes.sim.bean<EcsWorld>().entityCount
    val ofGateway = nodes.gateway.bean<EcsWorld>().entityCount

    assertTrue(ofSim > 0, "the scenario data puts bestias into the world")
    assertEquals(0, ofGateway)
  }

  @Test
  fun `the ids of one node are never those of the other`() {
    val ofSim = List(IDS) { nodes.sim.bean<EntityIdGenerator>().nextId() }
    val ofGateway = List(IDS) { nodes.gateway.bean<EntityIdGenerator>().nextId() }

    assertEquals(2 * IDS, (ofSim + ofGateway).toSet().size)
    assertNotEquals(nodes.sim.bean<EntityIdGenerator>(), nodes.gateway.bean<EntityIdGenerator>())
  }

  @Test
  fun `a job that must run once is held by one node`() {
    val leases = listOf(nodes.sim, nodes.gateway).map { it.bean<JobLeases>() }

    await().atMost(LEASE_WAIT).until { leases.count { it.holds(JobLeases.DUE_DATES) } == 1 }
    repeat(CHECKS) {
      assertTrue(leases.count { it.holds(JobLeases.DUE_DATES) } <= 1, "two nodes hold one lease")
      Thread.sleep(CHECK_PAUSE_MILLIS)
    }
  }

  private companion object {
    const val IDS = 1000
    const val CHECKS = 20
    const val CHECK_PAUSE_MILLIS = 100L
    val LEASE_WAIT: Duration = Duration.ofSeconds(15)
  }
}
