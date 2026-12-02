package net.bestia.zone.blackboard.bounty

import net.bestia.zone.blackboard.CommissionKind
import net.bestia.zone.blackboard.persistence.BlackboardPostingRepository
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.quest.ObjectiveKind
import net.bestia.zone.quest.QuestArea
import net.bestia.zone.quest.QuestChangedEvent
import net.bestia.zone.quest.QuestService
import org.springframework.boot.context.event.ApplicationReadyEvent
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Component
import org.springframework.transaction.event.TransactionPhase
import org.springframework.transaction.event.TransactionalEventListener

/**
 * The species bounties that take kills now, by species, for the kill observer on the tick. Read again off the tick
 * whenever a quest changes, so a new signer counts from its next kill.
 */
@Component
class OpenBounties(
  private val postings: BlackboardPostingRepository,
  private val quests: QuestService,
  private val jobs: AsyncJobExecutor,
) {

  data class SpeciesBounty(val questId: Long, val area: QuestArea?, val signers: Set<Long>)

  @Volatile
  private var bySpecies: Map<Long, List<SpeciesBounty>> = emptyMap()

  /** Read on the tick. */
  fun ofSpecies(speciesId: Long): List<SpeciesBounty> = bySpecies[speciesId].orEmpty()

  @EventListener(ApplicationReadyEvent::class)
  fun onReady() {
    jobs.submit(REFRESH_KEY) { refresh() }
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
  fun onQuestChanged(event: QuestChangedEvent) {
    jobs.submit(REFRESH_KEY) { refresh() }
  }

  fun refresh() {
    bySpecies = postings.findAllByKindAndSettledFalse(CommissionKind.BOUNTY)
      .mapNotNull { posting ->
        val kill = quests.objectivesOf(posting.questId).singleOrNull { it.kind == ObjectiveKind.KILL } ?: return@mapNotNull null
        val speciesId = kill.speciesId ?: return@mapNotNull null
        speciesId to SpeciesBounty(posting.questId, kill.area, quests.acceptersOf(posting.questId))
      }
      .groupBy({ it.first }, { it.second })
  }

  private companion object {
    const val REFRESH_KEY = "open-bounties"
  }
}
