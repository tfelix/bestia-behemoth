package net.bestia.zone.faction.skill

import net.bestia.zone.casting.TempleRite
import net.bestia.zone.faction.temple.TempleSites
import org.springframework.stereotype.Component

/** Flux Rite (`skills.yml` FACTION_FLUX_RITE), Chaos's rank 2 rite: raises the province's mana. */
@Component
class FactionFluxRite(sites: TempleSites) : TempleRiteSkill(sites, TempleRite.FLUX)
