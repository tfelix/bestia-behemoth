package net.bestia.zone.cards.pack

import net.bestia.zone.battle.attack.ThreadLocalRandomSource
import net.bestia.zone.ecs.core.World
import net.bestia.zone.item.script.ItemScript
import net.bestia.zone.script.ScriptArgs
import net.bestia.zone.util.EntityId
import java.util.Random

/** Opening a First Hunt booster: fifteen cards drawn fresh, see [CardPacks.drawBooster]. */
class CardBoosterScript(
  private val packs: CardPacks,
  private val opening: CardPackOpening,
  private val random: Random = ThreadLocalRandomSource,
) : ItemScript {

  override val itemId: Long = packs.booster.itemId

  override fun execute(world: World, userId: EntityId, args: ScriptArgs): Boolean {
    return opening.open(world, userId, itemId, packs.drawBooster(random))
  }
}
