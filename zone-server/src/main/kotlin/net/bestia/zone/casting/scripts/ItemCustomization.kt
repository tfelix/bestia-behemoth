package net.bestia.zone.casting.scripts

import net.bestia.zone.battle.LineOfSightService
import net.bestia.zone.casting.CraftingSkillStrategy
import org.springframework.stereotype.Component

/**
 * Item Customization (`M_ITEM_CUSTOMIZATION` in `skills.yml`): cuts rune slots into a finished item, at a workbench.
 *
 * Uses a workbench and never builds one - that is Carpentry's job, and this skill sits behind it in the tree
 * anyway. Its level decides three things, all in `CraftBonusService`: `+10%` success a level, a destroy
 * chance on failure falling from 30% to 12%, and the hard cap of one slot up to level 3 and three from level 4.
 *
 * The cap is a cap rather than a bonus, so a level 3 crafter cannot cut a second slot however lucky they get.
 * What fills a slot is an Essence Gem, which an Artificer etches out of a Bestia with Runic Etching.
 */
@Component
class ItemCustomization(losService: LineOfSightService) : CraftingSkillStrategy(losService)
