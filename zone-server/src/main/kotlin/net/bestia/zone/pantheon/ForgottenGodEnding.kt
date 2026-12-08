package net.bestia.zone.pantheon

import net.bestia.worldgen.core.Actor
import net.bestia.worldgen.core.ActorType
import net.bestia.worldgen.core.EventKind
import net.bestia.zone.account.persistence.MasterRepository
import net.bestia.zone.chronicle.LivingChronicle
import net.bestia.zone.quest.QuestService
import net.bestia.zone.questgen.seed.QuestSeed
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional

/**
 * Once the last temple took its offering, the town that asked takes the forgotten god in as its second patron, and
 * the history names the masters who did most for it. That closes the god's story for the world.
 */
@Component
class ForgottenGodEnding(
  private val quests: QuestService,
  private val secondPatrons: SecondPatrons,
  private val chronicle: LivingChronicle,
  private val masters: MasterRepository,
) {

  /** Joins the caller's transaction. */
  @Transactional
  fun remember(seed: QuestSeed, questId: Long) {
    val town = seed.askingTown ?: return
    val god = seed.subject
    secondPatrons.record(town, god.index)

    for (masterId in mainHelpersOf(questId)) {
      val name = masters.findByIdOrNull(masterId)?.name ?: continue
      chronicle.record(EventKind.GOD_REMEMBERED, listOf(god, Actor(ActorType.SETTLEMENT, town)), by = LivingChronicle.Doer(masterId, name))
    }
  }

  private fun mainHelpersOf(questId: Long): List<Long> {
    return quests.contributionsOf(questId).entries
      .sortedWith(compareByDescending<Map.Entry<Long, Int>> { it.value }.thenBy { it.key })
      .take(MAIN_HELPERS)
      .map { it.key }
  }

  private companion object {
    /** The history has room for a few names, not for everyone who carried a stone. */
    const val MAIN_HELPERS = 3
  }
}
