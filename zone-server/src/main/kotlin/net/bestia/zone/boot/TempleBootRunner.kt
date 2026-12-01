package net.bestia.zone.boot

import net.bestia.zone.ecs.core.World
import net.bestia.zone.faction.temple.TempleBindings
import net.bestia.zone.faction.temple.TempleRegistry
import net.bestia.zone.faction.temple.TempleSites
import org.springframework.boot.CommandLineRunner
import org.springframework.core.annotation.Order
import org.springframework.stereotype.Component

/** Restores the Orders' temples and gives their sites back to their Orders, once the construction sites are back. */
@Component
@Order(115)
class TempleBootRunner(
  private val temples: TempleRegistry,
  private val sites: TempleSites,
  private val bindings: TempleBindings,
  private val world: World,
) : CommandLineRunner {

  override fun run(vararg args: String?) {
    temples.restoreAll()
    bindings.restoreAll()
    sites.restoreOwners(world)
    sites.raiseAll(world)
  }
}
