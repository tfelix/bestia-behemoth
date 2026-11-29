package net.bestia.zone.faction.skill

import net.bestia.zone.casting.TempleRite
import net.bestia.zone.faction.temple.TempleSites
import org.springframework.stereotype.Component

/** Counterweight (`skills.yml` FACTION_COUNTERWEIGHT), the Circle's rank 3 rite: moves the mana toward the band. */
@Component
class FactionCounterweight(sites: TempleSites) : TempleRiteSkill(sites, TempleRite.COUNTERWEIGHT)
