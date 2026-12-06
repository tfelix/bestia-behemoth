package net.bestia.zone.casting.scripts

import net.bestia.zone.battle.LineOfSightService
import net.bestia.zone.casting.CraftingSkillStrategy
import org.springframework.stereotype.Component

/**
 * Mana Harvester (`M_MANA_HARVESTER` in `skills.yml`): the cast opens the crafting window on the Mana Harvester Kit. The harvester
 * itself is worked through its device window, which clicking it opens.
 */
@Component
class ManaHarvester(losService: LineOfSightService) : CraftingSkillStrategy(losService)
