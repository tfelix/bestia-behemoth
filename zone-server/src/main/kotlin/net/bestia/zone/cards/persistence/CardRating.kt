package net.bestia.zone.cards.persistence

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import net.bestia.zone.cards.match.Elo

/** How well a master plays the card game. A master without a row has played no rated match yet. */
@Entity
@Table(name = "card_rating")
class CardRating(
  @Id
  @Column(name = "master_id")
  val masterId: Long,

  @Column(name = "rating", nullable = false)
  var rating: Int = Elo.START,

  @Column(name = "wins", nullable = false)
  var wins: Int = 0,

  @Column(name = "losses", nullable = false)
  var losses: Int = 0,

  @Column(name = "draws", nullable = false)
  var draws: Int = 0,
)
