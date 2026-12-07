package net.bestia.zone.postal.office

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.account.persistence.MasterRepository
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.postal.LetterService
import net.bestia.zone.postal.persistence.ParcelRepository
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.prop.PlayerStructureDestroyedEvent
import net.bestia.zone.settlement.TownFellEvent
import net.bestia.zone.settlement.TownRegistry
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionTemplate

/**
 * The docs' "Losing an Office": a post office knocked down, or one whose town's sign fell while the building still
 * stands. Its mail goes on through the nearest other office with its promise kept, and its residents get that office
 * as their home and a pigeon to say so.
 */
@Component
class PlayerOfficeClosure(
  private val offices: PostOffices,
  private val towns: TownRegistry,
  private val masters: MasterRepository,
  private val parcels: ParcelRepository,
  private val letters: LetterService,
  private val jobs: AsyncJobExecutor,
  private val transactions: TransactionTemplate,
) {

  /** On the tick, which is where [PostOffices] may be asked; the rows are moved in a job. */
  @EventListener
  fun onFell(event: TownFellEvent) {
    close(event.townId, "The sign of ${event.name} has fallen, and its post office with it.")
  }

  /** A town that fell already closed its office; only one knocked down in a standing town is news. */
  @EventListener
  fun onDestroyed(event: PlayerStructureDestroyedEvent) {
    if (event.kind != StaticEntityKind.POST_OFFICE) return
    val town = towns.standingAt(event.position) ?: return

    close(town.id, "The post office of ${town.name} was destroyed.")
  }

  private fun close(townId: Long, why: String) {
    val lost = PostOffices.PLAYER_OFFICE_BASE + townId.toInt()
    val successor = offices.successorOf(lost) ?: return
    val successorName = offices.officeOf(successor)?.name ?: return

    jobs.submit(lost) { move(lost, successor, why, successorName) }
  }

  private fun move(lost: Int, successor: Int, why: String, successorName: String) {
    val residents = transactions.execute {
      for (parcel in parcels.findByOriginOfficeOrDestinationOffice(lost, lost)) {
        if (parcel.originOffice == lost && parcel.sackInstanceId == null) parcel.originOffice = successor
        if (parcel.destinationOffice == lost) parcel.destinationOffice = successor
      }

      masters.findAllByHomePostOffice(lost).onEach { it.homePostOffice = successor }.map { it.id }
    }.orEmpty()

    for (masterId in residents) {
      letters.postNotice(
        masterId,
        SENDER_NAME,
        "Your post office is closed",
        "$why Your mail now goes to $successorName.",
      )
    }
    LOG.info { "Office $lost closed; ${residents.size} resident(s) and its mail moved to $successor" }
  }

  private companion object {
    val LOG = KotlinLogging.logger { }

    const val SENDER_NAME = "The Post"
  }
}
