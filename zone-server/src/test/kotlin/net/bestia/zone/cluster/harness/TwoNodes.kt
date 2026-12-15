package net.bestia.zone.cluster.harness

import net.bestia.zone.ZoneServerApplication
import net.bestia.zone.cluster.link.InMemoryLinkHub
import org.springframework.boot.WebApplicationType
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.context.ApplicationContextInitializer
import org.springframework.context.ConfigurableApplicationContext
import java.util.concurrent.atomic.AtomicInteger

/**
 * Two zone nodes in this JVM, on one database of their own and one in-memory link.
 *
 * [sim] starts first, on an empty database: it creates the schema, the world and the scenario data, and it
 * simulates the whole world. [gateway] joins the database as it is and owns no ground. Both register as nodes,
 * so each has its own id, start number and leases.
 */
class TwoNodes(gatewayProperties: List<String> = emptyList()) : AutoCloseable {

  private val hub = InMemoryLinkHub()

  /** Its own database: creating the schema anew would pull the rows from under the test contexts kept for later. */
  private val database = "two-nodes-${DATABASES.incrementAndGet()}"

  var sim: ZoneNode = start(SIM_NODE_ID, "spring.jpa.hibernate.ddl-auto=create")
    private set

  val gateway: ZoneNode = start(
    GATEWAY_NODE_ID,
    "spring.jpa.hibernate.ddl-auto=none",
    "zone.cluster.simulates-world=false",
    "test.scenario-data=false",
    *gatewayProperties.toTypedArray(),
  )

  private fun start(nodeId: Int, vararg properties: String): ZoneNode {
    // As arguments: they must win over the profile's files, which `properties` would not.
    val overrides = listOf(
      "zone.shard-id=$nodeId",
      "zone.cluster.node-registration=true",
      "spring.datasource.url=jdbc:h2:mem:$database",
    ) + properties
    val context = SpringApplicationBuilder(ZoneServerApplication::class.java)
      .web(WebApplicationType.NONE)
      .profiles("no-socket", "test")
      .initializers(ApplicationContextInitializer<ConfigurableApplicationContext> { starting ->
        starting.beanFactory.registerSingleton("inMemoryLinkHub", hub)
      })
      .run(*overrides.map { "--$it" }.toTypedArray())

    return ZoneNode(nodeId, context)
  }

  /** Stops the node that simulates and starts it again on the database it left, as a restarted process would. */
  fun restartSim() {
    sim.context.close()
    sim = start(SIM_NODE_ID, "spring.jpa.hibernate.ddl-auto=none", "test.scenario-data=false")
  }

  /** The gateway first: the node that simulates saves the world on its way out. */
  override fun close() {
    gateway.context.close()
    sim.context.close()
  }

  companion object {
    private val DATABASES = AtomicInteger()

    /** Not 1, which every other test context uses without registering it. */
    const val SIM_NODE_ID = 21
    const val GATEWAY_NODE_ID = 22
  }
}
