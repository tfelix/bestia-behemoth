package net.bestia.zone.boot

import net.bestia.zone.cluster.ClusterConfig
import net.bestia.zone.cluster.MoveGroups
import org.springframework.boot.CommandLineRunner
import org.springframework.core.annotation.Order
import org.springframework.stereotype.Component

/**
 * Writes which cells move between nodes together. After the towns (`@Order(113)`) and the Strongholds
 * (`@Order(114)`), which say where their ground is.
 */
@Component
@Order(117)
class MoveGroupBootRunner(
  private val groups: MoveGroups,
  private val config: ClusterConfig,
) : CommandLineRunner {

  override fun run(vararg args: String?) {
    // A node that claims no cells wrote no rows either, and the node that did has grouped them.
    if (!config.nodeRegistration || !config.simulatesWorld) return

    groups.refresh()
  }
}
