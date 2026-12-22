package net.bestia.zone.cluster.harness

import net.bestia.zone.ZoneServerApplication
import net.bestia.zone.cluster.link.InMemoryLinkHub
import org.springframework.boot.WebApplicationType
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.context.ApplicationContextInitializer
import org.springframework.context.ConfigurableApplicationContext
import java.util.concurrent.atomic.AtomicInteger

/** Starts zone nodes in this JVM that share one database of their own and one in-memory link. */
class TestCluster(name: String) {

  private val hub = InMemoryLinkHub()

  /** Its own database: creating the schema anew would pull the rows from under the test contexts kept for later. */
  private val database = "$name-${DATABASES.incrementAndGet()}"

  /** Each node registers, so it has its own id, start number and leases. */
  fun start(nodeId: Int, vararg properties: String): ZoneNode {
    // As arguments: they must win over the profile's files, which `properties` would not.
    val overrides = listOf(
      "zone.shard-id=$nodeId",
      "zone.cluster.node-registration=true",
      "spring.datasource.url=jdbc:h2:mem:$database;MODE=MariaDB",
      // Micrometer's Logback binder leaves a listener on the JVM's one logger context, which would hold a
      // closed node and its whole world until the suite ends.
      "spring.autoconfigure.exclude=$LOGBACK_METRICS",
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

  private companion object {
    val DATABASES = AtomicInteger()

    const val LOGBACK_METRICS = "org.springframework.boot.actuate.autoconfigure.metrics.LogbackMetricsAutoConfiguration"
  }
}
