package net.bestia.zone.casting.scripts

import net.bestia.zone.battle.LineOfSightService
import net.bestia.zone.casting.CraftingSkillStrategy
import org.springframework.stereotype.Component

/**
 * Magic Artisan (`M_MAGIC_ARTISAN` in `skills.yml`): the cast opens the crafting window on the Enchantment Altar Kit, or, at an
 * Altar, on the bindings. A binding itself is started from the Altar's window and runs on its own, see `artificer.altar`.
 */
@Component
class MagicArtisan(losService: LineOfSightService) : CraftingSkillStrategy(losService)
