package net.bestia.zone.cards.persistence

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.IdClass
import jakarta.persistence.Table
import java.io.Serializable
import java.time.LocalDate

/** How many of one good the card dealer of one settlement sold in the week that began on [weekStart]. */
@Entity
@Table(name = "card_dealer_stock")
@IdClass(CardDealerStock.Key::class)
class CardDealerStock(
  @Id
  @Column(name = "settlement_index", nullable = false)
  var settlementIndex: Int = 0,

  @Id
  @Column(name = "item_id", nullable = false)
  var itemId: Long = 0,

  @Column(name = "week_start", nullable = false)
  var weekStart: LocalDate = LocalDate.EPOCH,

  @Column(name = "sold", nullable = false)
  var sold: Int = 0,
) {

  data class Key(var settlementIndex: Int = 0, var itemId: Long = 0) : Serializable
}
