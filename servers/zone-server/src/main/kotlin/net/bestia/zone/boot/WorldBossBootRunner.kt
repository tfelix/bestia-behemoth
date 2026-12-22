package net.bestia.zone.boot

import net.bestia.zone.worldboss.WorldBosses
import org.springframework.boot.CommandLineRunner
import org.springframework.core.annotation.Order
import org.springframework.stereotype.Component

/** Loads what the world bosses were doing. A lair seen for the first time gets its boss from `BossPlanner`. */
@Component
@Order(107)
class WorldBossBootRunner(private val bosses: WorldBosses) : CommandLineRunner {

  override fun run(vararg args: String?) {
    bosses.forgetOtherWorlds()
    bosses.refresh()
  }
}
