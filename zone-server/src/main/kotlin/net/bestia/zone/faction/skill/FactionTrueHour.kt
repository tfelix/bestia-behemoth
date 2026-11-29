package net.bestia.zone.faction.skill

import net.bestia.zone.casting.SkillWorld
import net.bestia.zone.faction.temple.TempleSites
import org.springframework.stereotype.Component

/** True Hour (`skills.yml` FACTION_TRUE_HOUR), the Circle's rank 4 skill: the World Gauge anywhere. */
@Component
class FactionTrueHour(sites: TempleSites) : TempleReadingSkill(sites, Where.ANYWHERE) {

  override fun read(world: SkillWorld) {
    world.readWorldGauge()
  }
}
