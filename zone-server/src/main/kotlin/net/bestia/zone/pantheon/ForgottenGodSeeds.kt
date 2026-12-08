package net.bestia.zone.pantheon

import net.bestia.worldgen.core.Actor
import net.bestia.worldgen.core.ActorType
import net.bestia.worldgen.core.ThreadKind
import net.bestia.worldgen.vector.Vec2d
import net.bestia.zone.chronicle.LivingChronicle
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.questgen.QuestgenConfig
import net.bestia.zone.questgen.seed.QuestSeed
import net.bestia.zone.questgen.seed.QuestSeedSource
import net.bestia.zone.world.SettlementLoreService
import net.bestia.zone.world.WorldService
import org.springframework.stereotype.Component
import kotlin.math.hypot

/**
 * The gods nobody worships any more, each with the shrine that fell last, which the temple towns nearest it ask to
 * be raised; the nearest of them takes the god in at the end. Not one of the
 * [net.bestia.zone.questgen.seed.ThreadSeeds]: the shrine needs the god's own good, which questgen cannot know.
 */
@Component
class ForgottenGodSeeds(
  private val chronicle: LivingChronicle,
  private val worldService: WorldService,
  private val temples: TempleTowns,
  private val items: ItemTemplateRegistry,
  private val config: QuestgenConfig,
) : QuestSeedSource {

  override fun seeds(): List<QuestSeed> {
    val stone = items.idOf(config.idolStoneItem) ?: return emptyList()

    return chronicle.openThreads().filter { it.kind == ThreadKind.FORGOTTEN_GOD }.mapNotNull { thread ->
      val (god, shrine) = thread.actors.takeIf { it.size >= 2 } ?: return@mapNotNull null
      seedOf(god, shrine, stone)
    }
  }

  private fun seedOf(god: Actor, shrine: Actor, stone: Long): QuestSeed? {
    val domain = worldService.generated.world.chronicle.deities.getOrNull(god.index)?.domain ?: return null
    val good = items.idOf(DomainCustoms.of(domain).favoured.templeGood) ?: return null
    val at = positionOf(shrine) ?: return null
    val towns = temples.centres.entries
      .sortedBy { (_, centre) -> hypot(centre.x - at.x, centre.y - at.y) }
      .take(ASKING_TOWNS)
      .map { Actor(ActorType.SETTLEMENT, it.key) }
    if (towns.size < ASKING_TOWNS) return null

    return QuestSeed(
      QuestSeed.Kind.FORGOTTEN_GOD,
      god,
      others = listOf(shrine) + towns,
      uniqueness = QuestSeed.Uniqueness.SHARED,
      materials = listOf(QuestSeed.Need(stone, config.idolStoneUnits), QuestSeed.Need(good, config.idolGoodsUnits)),
    )
  }

  private fun positionOf(shrine: Actor): Vec2d? {
    return when (shrine.type) {
      ActorType.SETTLEMENT -> SettlementLoreService.settlementPositions(worldService.generated)[shrine.index]
      ActorType.SITE -> worldService.generated.world.chronicle.sites.getOrNull(shrine.index)?.position
      else -> null
    }
  }

  private companion object {
    /** The temple towns that miss the god most: the ones nearest its shrine. */
    const val ASKING_TOWNS = 3
  }
}
