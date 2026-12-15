package net.bestia.zone.faction.skill

import net.bestia.zone.casting.SkillWorld
import net.bestia.zone.faction.temple.TempleSites
import org.springframework.stereotype.Component

/** Read the Flux (`skills.yml` FACTION_READ_THE_FLUX), every Order's rank 1 skill at its temple. */
@Component
class FactionReadTheFlux(sites: TempleSites) : TempleReadingSkill(sites, Where.TEMPLE) {

  override fun read(world: SkillWorld) {
    world.readTheFlux()
  }
}
