package net.bestia.zone.blackboard.transport

import net.bestia.zone.blackboard.CommissionKind
import net.bestia.zone.blackboard.persistence.BlackboardPostingRepository
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.quest.QuestChangedEvent
import org.springframework.boot.context.event.ApplicationReadyEvent
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Component
import org.springframework.transaction.event.TransactionPhase
import org.springframework.transaction.event.TransactionalEventListener

/**
 * The crates bestias carry for their masters, and the town each is for, so a bestia's AI knows on the tick when it
 * has arrived. Read again off the tick whenever a quest changes.
 */
@Component
class OpenTransports(
  private val postings: BlackboardPostingRepository,
  private val jobs: AsyncJobExecutor,
) {

  @Volatile
  private var destinationByCrate: Map<Long, Int> = emptyMap()

  /** The settlement crate [crateId] is to be handed over in, or null when no running job is behind it. */
  fun destinationOf(crateId: Long): Int? = destinationByCrate[crateId]

  @EventListener(ApplicationReadyEvent::class)
  fun onReady() {
    jobs.submit(REFRESH_KEY) { refresh() }
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
  fun onQuestChanged(event: QuestChangedEvent) {
    jobs.submit(REFRESH_KEY) { refresh() }
  }

  fun refresh() {
    destinationByCrate = postings.findAllByKindAndSettledFalse(CommissionKind.TRANSPORT)
      .filter { it.accepterBestiaId != null }
      .mapNotNull { posting -> posting.crateInstanceId?.let { crate -> posting.destinationSettlement?.let { crate to it } } }
      .toMap()
  }

  private companion object {
    const val REFRESH_KEY = "open-transports"
  }
}
