package net.bestia.zone.faction.skill

import net.bestia.zone.casting.SkillWorld
import net.bestia.zone.faction.temple.TempleSites
import org.springframework.stereotype.Component

/** World Gauge (`skills.yml` FACTION_WORLD_GAUGE), every Order's rank 4 skill at its citadel. */
@Component
class FactionWorldGauge(sites: TempleSites) : TempleReadingSkill(sites, Where.CITADEL) {

  override fun read(world: SkillWorld) {
    world.readWorldGauge()
  }
}
