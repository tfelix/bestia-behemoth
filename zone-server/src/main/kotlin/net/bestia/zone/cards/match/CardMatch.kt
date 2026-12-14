package net.bestia.zone.cards.match

import net.bestia.zone.util.AccountId
import net.bestia.zone.util.EntityId

/**
 * One challenge and, once accepted, the match it became. The challenger sits first. Transitions run inside
 * `synchronized(match)`: actions come in on IO threads while the clock ticks on a scheduler thread.
 */
class CardMatch(
  val id: Long,
  val challenger: Side,
  val target: Side,
  /** The challenger's deck, dealt as the table deals it. */
  val challengerDeckId: Long,
  /** On the zone's clock. */
  val challengedAtMs: Long,
) {

  var status: Status = Status.PENDING

  val sides: List<Side>
    get() {
      return listOf(challenger, target)
    }

  val names: Map<CardSeat, String>
    get() {
      return mapOf(CardSeat.FIRST to challenger.name, CardSeat.SECOND to target.name)
    }

  fun sideOf(accountId: AccountId): Side? {
    return sides.firstOrNull { it.accountId == accountId }
  }

  fun sideAt(seat: CardSeat): Side {
    return if (seat == CardSeat.FIRST) challenger else target
  }

  data class Side(
    val accountId: AccountId,
    val masterId: Long,
    val entityId: EntityId,
    val name: String,
    val seat: CardSeat,
  )

  enum class Status { PENDING, RUNNING, ENDED }
}
