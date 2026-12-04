package net.bestia.zone.townworks.persistence

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.transaction.annotation.Transactional

/** `findAll()` for the boot load: one row per work somebody gave to, a few dozen. */
interface TownWorkRecordRepository : JpaRepository<TownWorkRecord, TownWorkRecord.Key> {

  @Transactional
  fun deleteAllByIdSettlement(settlement: Int)
}
