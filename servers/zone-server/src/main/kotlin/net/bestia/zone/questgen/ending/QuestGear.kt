package net.bestia.zone.questgen.ending

import net.bestia.zone.battle.attack.ThreadLocalRandomSource
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.item.ecs.ObtainItemIntent.CreateItemIntent
import net.bestia.zone.item.stat.ItemStatCatalog
import net.bestia.zone.item.stat.ItemStatRoller
import org.springframework.stereotype.Component
import java.util.Random

/**
 * A piece of gear a family gives for a quest of [level]: something a master of that level can use, rolled up to
 * that level. A finer gift rolls higher and opens sockets more often.
 */
@Component
class QuestGear(
  private val items: ItemTemplateRegistry,
  private val stats: ItemStatCatalog,
  private val roller: ItemStatRoller,
  private val random: Random = ThreadLocalRandomSource,
) {

  fun at(level: Int, finer: Boolean): CreateItemIntent? {
    val usable = stats.withRandomStats().filter { (items.baseLevelOf(it) ?: Int.MAX_VALUE) <= level }
    // The best a master of that level can wear, not a beginner's dagger.
    val fitting = usable.sortedByDescending { items.baseLevelOf(it) }.take(CHOICES)
    if (fitting.isEmpty()) return null

    val itemId = fitting[random.nextInt(fitting.size)]
    val cap = if (finer) level + FINER_LEVELS else level
    return CreateItemIntent(itemId, 1, roller.roll(stats.sheetOf(itemId), cap, chanceBonus = if (finer) FINER_CHANCE else 0))
  }

  private companion object {
    const val CHOICES = 8
    const val FINER_LEVELS = 10
    const val FINER_CHANCE = 15
  }
}
