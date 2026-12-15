package net.bestia.zone.boot

import net.bestia.zone.townworks.sign.TownSigns
import net.bestia.zone.ecs.core.World
import org.springframework.boot.CommandLineRunner
import org.springframework.core.annotation.Order
import org.springframework.stereotype.Component

/** Raises the town signs. After the quest boards (115), so the settlement fates and the books are loaded. */
@Component
@Order(116)
class TownSignBootRunner(
  private val signs: TownSigns,
  private val world: World,
) : CommandLineRunner {

  override fun run(vararg args: String?) {
    signs.raiseAll(world)
  }
}
