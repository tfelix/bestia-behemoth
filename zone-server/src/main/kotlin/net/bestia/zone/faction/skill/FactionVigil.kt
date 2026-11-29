package net.bestia.zone.faction.skill

import net.bestia.zone.casting.SkillWorld
import net.bestia.zone.faction.temple.TempleSites
import org.springframework.stereotype.Component

/** Vigil (`skills.yml` FACTION_VIGIL), Eternity's rank 3 skill at its temple. */
@Component
class FactionVigil(sites: TempleSites) : TempleReadingSkill(sites, Where.TEMPLE) {

  override fun read(world: SkillWorld) {
    world.keepVigil()
  }
}
