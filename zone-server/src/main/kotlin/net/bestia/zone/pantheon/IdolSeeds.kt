package net.bestia.zone.pantheon

import kotlin.math.hypot
import net.bestia.worldgen.core.Actor
import net.bestia.worldgen.core.ActorType
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.questgen.QuestgenConfig
import net.bestia.zone.questgen.seed.QuestSeed
import net.bestia.zone.questgen.seed.QuestSeedSource
import net.bestia.zone.world.SettlementLoreService
import net.bestia.zone.world.WorldRecreatedEvent
import net.bestia.zone.world.WorldService
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Component

/**
 * The fallen idol of each ruined town, while it lies there. The nearest town that keeps the same god asks for it to
 * be raised; an idol whose god no town keeps any more stays where it fell.
 */
@Component
class IdolSeeds(
  private val worldService: WorldService,
  private val patrons: TownPatrons,
  private val temples: TempleTowns,
  private val raised: RaisedIdols,
  private val items: ItemTemplateRegistry,
  private val config: QuestgenConfig,
) : QuestSeedSource {

  /** Each ruin and the town that asks for its idol. Ruins and towns do not move, so worked out once per world. */
  @Volatile
  private var askers: Map<Int, Int>? = null

  override fun seeds(): List<QuestSeed> {
    val stone = items.idOf(config.idolStoneItem) ?: return emptyList()

    return askersByRuin().filterKeys { !raised.isRaised(Actor(ActorType.SETTLEMENT, it)) }.mapNotNull { (ruin, town) -> seedOf(ruin, town, stone) }
  }

  @EventListener
  fun handleWorldRecreated(event: WorldRecreatedEvent) {
    askers = null
  }

  private fun seedOf(ruin: Int, town: Int, stone: Long): QuestSeed? {
    val domain = patrons.of(ruin)?.domain ?: return null
    val good = items.idOf(DomainCustoms.of(domain).favoured.templeGood) ?: return null

    return QuestSeed(
      QuestSeed.Kind.IDOL_RESTORE,
      Actor(ActorType.SETTLEMENT, ruin),
      others = listOf(Actor(ActorType.SETTLEMENT, town)),
      uniqueness = QuestSeed.Uniqueness.SHARED,
      materials = listOf(QuestSeed.Need(stone, config.idolStoneUnits), QuestSeed.Need(good, config.idolGoodsUnits)),
    )
  }

  private fun askersByRuin(): Map<Int, Int> {
    askers?.let { return it }

    val chronicle = worldService.generated.world.chronicle
    val positions = SettlementLoreService.settlementPositions(worldService.generated)
    val found = chronicle.settlements.filter { it.isRuin }.mapNotNull { record ->
      val ruin = record.index
      val deity = patrons.of(ruin)?.deity ?: return@mapNotNull null
      val at = positions[ruin] ?: return@mapNotNull null
      val town = temples.centres.entries
        .filter { (town, _) -> patrons.of(town)?.deity == deity }
        .minByOrNull { (_, centre) -> hypot(centre.x - at.x, centre.y - at.y) }
        ?: return@mapNotNull null
      ruin to town.key
    }.toMap()

    return found.also { askers = it }
  }
}
