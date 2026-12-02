package net.bestia.zone.blackboard

import net.bestia.zone.account.persistence.MasterRepository
import net.bestia.zone.identity.BestiaEntities
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Component

/** Fills in the names the tick did not know at a board: a bestia's master need not be in the world. Off the tick. */
@Component
class BoardVisitNames(
  private val masters: MasterRepository,
  private val bestias: BestiaEntities,
) {

  fun filledIn(visit: BoardVisit): BoardVisit {
    val worker = visit.worker ?: return visit
    val masterName = visit.masterName.ifEmpty { masters.findByIdOrNull(visit.masterId)?.name.orEmpty() }

    return visit.copy(masterName = masterName, worker = worker.copy(name = bestias.nameOf(worker.playerBestiaId)))
  }
}
