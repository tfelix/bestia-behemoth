package net.bestia.zone.casting.scripts

import net.bestia.zone.battle.LineOfSightService
import net.bestia.zone.casting.CraftingSkillStrategy
import org.springframework.stereotype.Component

/**
 * Manaflow Expert (`M_MANAFLOW_EXPERT` in `skills.yml`): the cast opens the crafting window on its parts, which are shaped at a Gem Cut
 * Station. A rank reaches crystals one tier above it; that is the recipes' required levels, not a rule in code.
 */
@Component
class ManaflowExpert(losService: LineOfSightService) : CraftingSkillStrategy(losService)
