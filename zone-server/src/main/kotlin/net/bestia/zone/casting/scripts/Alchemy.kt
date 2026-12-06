package net.bestia.zone.casting.scripts

import net.bestia.zone.battle.LineOfSightService
import net.bestia.zone.casting.CraftingSkillStrategy
import org.springframework.stereotype.Component

/** Alchemy (`M_ALCHEMY` in `skills.yml`): brews potions at an Alchemy Laboratory. */
@Component
class Alchemy(losService: LineOfSightService) : CraftingSkillStrategy(losService)
