package net.bestia.zone.pantheon

import net.bestia.zone.battle.StatusEffectService
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.item.script.ItemScript
import net.bestia.zone.item.script.ItemScriptSource
import org.springframework.stereotype.Component

/** A [FeastLaurelScript] for each blessing theme's laurel in `items.yml`. */
@Component
class FeastLaurels(
  private val items: ItemTemplateRegistry,
  private val statusEffects: StatusEffectService,
) : ItemScriptSource {

  override fun scripts(): List<ItemScript> {
    return BlessingTheme.entries.map { theme ->
      val itemId = requireNotNull(items.idOf(theme.laurel)) { "items.yml has no ${theme.laurel}" }
      FeastLaurelScript(itemId, theme, statusEffects)
    }
  }
}
