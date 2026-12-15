package net.bestia.zone.questgen.heir

import net.bestia.worldgen.core.ActorType
import net.bestia.zone.item.ecs.ObtainItemIntent.CreateItemIntent
import net.bestia.zone.questgen.ending.QuestGear
import net.bestia.zone.questgen.persistence.HeirChestOpening
import net.bestia.zone.questgen.persistence.HeirChestOpeningRepository
import net.bestia.zone.questgen.offer.TownQuestLevels
import net.bestia.zone.questgen.persistence.StoredQuestPlanRepository
import net.bestia.zone.questgen.seed.QuestSeed
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

/** Each master of the heir guild takes one piece of fine gear from the house's chest, at the level of its quest. */
@Component
class HeirChestOpenings(
  private val repository: HeirChestOpeningRepository,
  private val plans: StoredQuestPlanRepository,
  private val levels: TownQuestLevels,
  private val gear: QuestGear,
  private val clock: Clock = Clock.systemUTC(),
) {

  /** @return what the master takes from the chest, or null when they opened it before */
  @Transactional
  fun open(tomb: HouseTombs.Tomb, masterId: Long): CreateItemIntent? {
    if (repository.existsByDynastyAndMasterId(tomb.dynasty, masterId)) return null

    val gift = gear.at(levelOf(tomb), finer = true) ?: return null
    repository.save(HeirChestOpening(dynasty = tomb.dynasty, masterId = masterId, openedAt = clock.instant()))

    return gift
  }

  /** The claim's quest; a town's own level for a house claimed before its quest was kept. */
  private fun levelOf(tomb: HouseTombs.Tomb): Int {
    return plans.findAllBySeedKindAndSubjectTypeAndSubjectIndex(QuestSeed.Kind.HOUSE_CLAIM, ActorType.FIGURE, tomb.last)
      .firstOrNull()?.plan?.suggestedLevel
      ?: levels.hardestFor(tomb.settlement)
  }
}
