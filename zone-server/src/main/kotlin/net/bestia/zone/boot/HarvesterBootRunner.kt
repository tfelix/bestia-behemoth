package net.bestia.zone.boot

import net.bestia.zone.artificer.harvester.Harvesters
import net.bestia.zone.prop.PlayerStructureRegistry
import org.springframework.boot.CommandLineRunner
import org.springframework.core.annotation.Order
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional

/** Loads the Mana Harvesters after the structures they stand in ([PlayerStructureBootRunner] is `@Order(4)`). */
@Component
@Order(5)
class HarvesterBootRunner(
  private val harvesters: Harvesters,
  private val structures: PlayerStructureRegistry,
) : CommandLineRunner {

  @Transactional
  override fun run(vararg args: String?) {
    harvesters.loadAll { structureId -> structures.of(structureId) != null }
  }
}
