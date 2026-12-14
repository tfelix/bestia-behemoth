package net.bestia.zone.cards.match

import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import net.bestia.zone.cards.persistence.CardRating
import net.bestia.zone.cards.persistence.CardRatingRepository
import org.junit.jupiter.api.Test
import java.util.Optional
import kotlin.test.assertEquals

class CardRatingsTest {

  private val stored = mutableMapOf<Long, CardRating>()
  private val repository = mockk<CardRatingRepository> {
    every { findById(any()) } answers { Optional.ofNullable(stored[firstArg()]) }
    val saved = slot<Iterable<CardRating>>()
    every { saveAll(capture(saved)) } answers { saved.captured.onEach { stored[it.masterId] = it }.toList() }
  }
  private val ratings = CardRatings(repository)

  @Test
  fun `a first match starts both masters at the start rating`() {
    val (winner, loser) = ratings.record(firstId = 1, secondId = 2, winnerId = 1)

    assertEquals(CardRatings.Change(before = 1000, after = 1016, wins = 1, losses = 0, draws = 0), winner)
    assertEquals(CardRatings.Change(before = 1000, after = 984, wins = 0, losses = 1, draws = 0), loser)
    assertEquals(1016, ratings.ratingOf(1))
  }

  @Test
  fun `a draw counts for both and moves the ratings closer`() {
    stored[1] = CardRating(1, rating = 1200)

    val (strong, weak) = ratings.record(firstId = 1, secondId = 2, winnerId = null)

    assertEquals(1192, strong.after)
    assertEquals(1008, weak.after)
    assertEquals(1, strong.draws)
    assertEquals(1, weak.draws)
  }
}
