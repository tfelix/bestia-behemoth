package net.bestia.zone.blackboard.bounty

import net.bestia.zone.blackboard.CommissionKind
import net.bestia.zone.blackboard.persistence.BlackboardPostingRepository
import net.bestia.zone.entity.observe.WorldTarget
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.quest.ObjectiveKind
import net.bestia.zone.quest.QuestArea
import net.bestia.zone.quest.QuestChangedEvent
import net.bestia.zone.quest.QuestService
import net.bestia.zone.quest.QuestSigner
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

  data class SpeciesBounty(val questId: Long, val area: QuestArea?, val signers: Set<QuestSigner>)

  data class LairBounty(val questId: Long, val signers: Set<QuestSigner>)

  @Volatile
  private var bySpecies: Map<Long, List<SpeciesBounty>> = emptyMap()

  /** The bounties on each world boss, by the feature id of its lair. */
  @Volatile
  private var byLair: Map<Long, List<LairBounty>> = emptyMap()

  /** Read on the tick. */
  fun ofSpecies(speciesId: Long): List<SpeciesBounty> = bySpecies[speciesId].orEmpty()

  /** The quests that pay for the boss of lair [featureId]. Read on the tick. */
  fun ofLair(featureId: Long): List<LairBounty> = byLair[featureId].orEmpty()

  /** The bounties on each marked master, by its master id. */
  @Volatile
  private var byMaster: Map<Long, List<Long>> = emptyMap()

  /** The quests that pay for master [masterId]. Read on the tick. */
  fun ofMaster(masterId: Long): List<Long> = byMaster[masterId].orEmpty()

  @EventListener(ApplicationReadyEvent::class)
  fun onReady() {
    jobs.submit(REFRESH_KEY) { refresh() }
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
  fun onQuestChanged(event: QuestChangedEvent) {
    jobs.submit(REFRESH_KEY) { refresh() }
  }

  fun refresh() {
    val kills = postings.findAllByKindAndSettledFalse(CommissionKind.BOUNTY).mapNotNull { posting ->
      quests.objectivesOf(posting.questId).singleOrNull { it.kind == ObjectiveKind.KILL }?.let { posting.questId to it }
    }
    val byTarget = kills.groupBy { (_, kill) -> kill.target?.kind }

    byLair = byTarget[WorldTarget.Kind.LAIR].orEmpty()
      .groupBy({ (_, kill) -> kill.target!!.key.toLong() }, { (questId, _) -> LairBounty(questId, quests.signersOf(questId)) })
    byMaster = byTarget[WorldTarget.Kind.MASTER].orEmpty().groupBy({ (_, kill) -> kill.target!!.key.toLong() }, { (questId, _) -> questId })
    val onSpecies = byTarget[null].orEmpty()
    bySpecies = onSpecies
      .mapNotNull { (questId, kill) -> kill.speciesId?.let { it to SpeciesBounty(questId, kill.area, quests.signersOf(questId)) } }
      .groupBy({ it.first }, { it.second })
  }

  private companion object {
    const val REFRESH_KEY = "open-bounties"
  }
}
