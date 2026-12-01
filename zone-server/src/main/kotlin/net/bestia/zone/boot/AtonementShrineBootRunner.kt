package net.bestia.zone.boot

import net.bestia.zone.atonement.ShrinesOfAtonement
import net.bestia.zone.ecs.core.World
import org.springframework.boot.CommandLineRunner
import org.springframework.core.annotation.Order
import org.springframework.stereotype.Component

/**
 * Raises the Shrines of Atonement. After [StatusEffectImporterBootRunner] (`@Order(104)`), because a shrine is
 * invulnerable from the moment it stands.
 */
@Component
@Order(112)
class AtonementShrineBootRunner(
  private val shrines: ShrinesOfAtonement,
  private val world: World,
) : CommandLineRunner {

  override fun run(vararg args: String?) {
    shrines.raiseAll(world)
  }
}
