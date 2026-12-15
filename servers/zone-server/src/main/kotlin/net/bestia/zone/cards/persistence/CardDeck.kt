package net.bestia.zone.cards.persistence

import jakarta.persistence.CollectionTable
import jakarta.persistence.Column
import jakarta.persistence.ElementCollection
import jakarta.persistence.Entity
import jakarta.persistence.FetchType
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Index
import jakarta.persistence.JoinColumn
import jakarta.persistence.MapKeyColumn
import jakarta.persistence.Table

/**
 * A deck a master built, saved on the zone so it is there on any client. It names rules cards, not card copies: the
 * master may sort copies between bag and albums, and a deck may be a draft that does not follow the rules yet.
 */
@Entity
@Table(name = "card_deck", indexes = [Index(name = "idx_card_deck_master", columnList = "master_id")])
class CardDeck(
  @Column(name = "master_id", nullable = false)
  val masterId: Long,

  @Column(name = "name", nullable = false, length = NAME_LENGTH)
  var name: String,
) {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  val id: Long = 0

  /** Copies by rules card id. */
  @ElementCollection(fetch = FetchType.EAGER)
  @CollectionTable(name = "card_deck_entry", joinColumns = [JoinColumn(name = "deck_id")])
  @MapKeyColumn(name = "card_rules_id")
  @Column(name = "copies", nullable = false)
  val cards: MutableMap<Int, Int> = mutableMapOf()

  companion object {
    const val NAME_LENGTH = 32
  }
}
