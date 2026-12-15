package net.bestia.zone.cards.persistence

import org.springframework.data.jpa.repository.JpaRepository

interface CardDeckRepository : JpaRepository<CardDeck, Long> {

  fun findAllByMasterIdOrderById(masterId: Long): List<CardDeck>

  fun findByIdAndMasterId(id: Long, masterId: Long): CardDeck?

  fun countByMasterId(masterId: Long): Long

  fun deleteAllByMasterId(masterId: Long)
}
