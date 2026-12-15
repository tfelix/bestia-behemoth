package net.bestia.zone.cards.match

import net.bestia.zone.cards.persistence.CardRating
import net.bestia.zone.cards.persistence.CardRatingRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
class CardRatings(private val ratings: CardRatingRepository) {

  data class Change(val before: Int, val after: Int, val wins: Int, val losses: Int, val draws: Int)

  fun ratingOf(masterId: Long): Int {
    return standing(masterId).after
  }

  /** The master's rating and record as they are. */
  fun standing(masterId: Long): Change {
    val rating = ratings.findById(masterId).orElseGet { CardRating(masterId) }
    return change(rating, rating.rating)
  }

  /** Rates one finished match. A null [winnerId] is a draw. Returns the change of [firstId], then of [secondId]. */
  @Transactional
  fun record(firstId: Long, secondId: Long, winnerId: Long?): Pair<Change, Change> {
    val first = ratings.findById(firstId).orElseGet { CardRating(firstId) }
    val second = ratings.findById(secondId).orElseGet { CardRating(secondId) }
    val firstBefore = first.rating
    val secondBefore = second.rating

    first.rating = Elo.next(firstBefore, secondBefore, scoreOf(firstId, winnerId))
    second.rating = Elo.next(secondBefore, firstBefore, scoreOf(secondId, winnerId))
    count(first, winnerId)
    count(second, winnerId)
    ratings.saveAll(listOf(first, second))
    return change(first, firstBefore) to change(second, secondBefore)
  }

  private fun scoreOf(masterId: Long, winnerId: Long?): Double {
    return when (winnerId) {
      null -> 0.5
      masterId -> 1.0
      else -> 0.0
    }
  }

  private fun count(rating: CardRating, winnerId: Long?) {
    when (winnerId) {
      null -> rating.draws++
      rating.masterId -> rating.wins++
      else -> rating.losses++
    }
  }

  private fun change(rating: CardRating, before: Int): Change {
    return Change(before, rating.rating, rating.wins, rating.losses, rating.draws)
  }
}
