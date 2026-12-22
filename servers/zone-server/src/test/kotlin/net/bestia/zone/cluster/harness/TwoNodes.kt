package net.bestia.zone.cluster.harness

/**
 * Two zone nodes in this JVM, on one database of their own and one in-memory link.
 *
 * [sim] starts first, on an empty database: it creates the schema, the world and the scenario data, and it
 * simulates the whole world. [gateway] joins the database as it is and owns no ground.
 *
 * Test classes share a pair through [SharedNodes.twoNodes]; one that needs its own properties makes and closes one.
 */
class TwoNodes(private val gatewayProperties: List<String> = emptyList()) : AutoCloseable {

  private val cluster = TestCluster("two-nodes")

  var sim: ZoneNode = start(SIM_NODE_ID, "spring.jpa.hibernate.ddl-auto=create")
    private set

  var gateway: ZoneNode = startGateway()
    private set

  private fun startGateway(): ZoneNode {
    return start(
      GATEWAY_NODE_ID,
      "spring.jpa.hibernate.ddl-auto=none",
      "zone.cluster.simulates-world=false",
      "test.scenario-data=false",
      *gatewayProperties.toTypedArray(),
    )
  }

  private fun start(nodeId: Int, vararg properties: String): ZoneNode {
    return cluster.start(nodeId, *properties)
  }

  /** Stops the node that simulates and starts it again on the database it left, as a restarted process would. */
  fun restartSim() {
    sim.close()
    sim = start(SIM_NODE_ID, "spring.jpa.hibernate.ddl-auto=none", "test.scenario-data=false")
  }

  /** Readies the nodes for the next test class: one the last class stopped runs again. */
  fun ready() {
    if (!sim.isRunning) restartSim()
    if (!gateway.isRunning) gateway = startGateway()
  }

  /** The gateway first: the node that simulates saves the world on its way out. */
  override fun close() {
    gateway.close()
    sim.close()
  }

  companion object {
    /** Not 1, which every other test context uses without registering it. */
    const val SIM_NODE_ID = 21
    const val GATEWAY_NODE_ID = 22
  }
}
