package net.bestia.zone.wanderer.persistence

import org.springframework.data.jpa.repository.JpaRepository

interface AcquaintanceRepository : JpaRepository<Acquaintance, Long> {

  fun findByMasterIdAndCharacterId(masterId: Long, characterId: String): Acquaintance?

  fun findAllByMasterId(masterId: Long): List<Acquaintance>
}
