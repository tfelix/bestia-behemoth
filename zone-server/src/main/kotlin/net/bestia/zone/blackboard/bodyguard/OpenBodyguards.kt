package net.bestia.zone.blackboard.bodyguard

import net.bestia.zone.blackboard.CommissionKind
import net.bestia.zone.blackboard.persistence.BlackboardPostingRepository
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.quest.QuestChangedEvent
import org.springframework.boot.context.event.ApplicationReadyEvent
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Component
import org.springframework.transaction.event.TransactionPhase
import org.springframework.transaction.event.TransactionalEventListener

/** The bodyguard jobs under way, for the watch on the tick. Read again off the tick whenever a quest changes. */
@Component
class OpenBodyguards(
  private val postings: BlackboardPostingRepository,
  private val jobs: AsyncJobExecutor,
) {

  /** Either side may be a master or one of its bestias, named by its bestia id. */
  data class Job(
    val questId: Long,
    val issuerMasterId: Long,
    val guardMasterId: Long,
    val destination: Int,
    val issuerBestiaId: Long? = null,
    val guardBestiaId: Long? = null,
  )

  @Volatile
  private var running: List<Job> = emptyList()

  /** Read on the tick. */
  fun running(): List<Job> = running

  @EventListener(ApplicationReadyEvent::class)
  fun onReady() {
    jobs.submit(REFRESH_KEY) { refresh() }
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
  fun onQuestChanged(event: QuestChangedEvent) {
    jobs.submit(REFRESH_KEY) { refresh() }
  }

  fun refresh() {
    running = postings.findAllByKindAndSettledFalse(CommissionKind.BODYGUARD).mapNotNull { posting ->
      val guard = posting.accepterMasterId ?: return@mapNotNull null
      val destination = posting.destinationSettlement ?: return@mapNotNull null
      Job(posting.questId, posting.posterMasterId, guard, destination, posting.posterBestiaId, posting.accepterBestiaId)
    }
  }

  private companion object {
    const val REFRESH_KEY = "open-bodyguards"
  }
}
