package net.bestia.zone.faction.skill

import net.bestia.zone.casting.TempleRite
import net.bestia.zone.faction.temple.TempleSites
import org.springframework.stereotype.Component

/** Quiet Rite (`skills.yml` FACTION_QUIET_RITE), Eternity's rank 2 rite: lowers the province's mana. */
@Component
class FactionQuietRite(sites: TempleSites) : TempleRiteSkill(sites, TempleRite.QUIET)
