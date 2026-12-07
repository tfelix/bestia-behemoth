package net.bestia.zone.pantheon

import net.bestia.worldgen.core.Actor
import net.bestia.worldgen.core.ActorType
import net.bestia.zone.questgen.seed.QuestSeed
import net.bestia.zone.questgen.seed.QuestSeedSource
import org.springframework.stereotype.Component

/** A temple whose priests have used up most of their god's favoured good. It asks for enough to be full again. */
@Component
class TempleNeedSeeds(
  private val stocks: TempleStocks,
  private val config: TempleConfig,
) : QuestSeedSource {

  override fun seeds(): List<QuestSeed> {
    return stocks.all()
      .filterValues { it < config.asksBelow }
      .mapNotNull { (town, units) -> seedOf(town, units) }
  }

  private fun seedOf(town: Int, units: Int): QuestSeed? {
    val good = stocks.goodOf(town) ?: return null

    return QuestSeed(
      QuestSeed.Kind.TEMPLE_NEED,
      Actor(ActorType.SETTLEMENT, town),
      uniqueness = QuestSeed.Uniqueness.SHARED,
      need = QuestSeed.Need(good, config.stockFull - units),
    )
  }
}
