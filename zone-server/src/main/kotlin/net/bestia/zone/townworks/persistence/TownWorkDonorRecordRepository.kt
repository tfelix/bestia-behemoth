package net.bestia.zone.townworks.persistence

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.transaction.annotation.Transactional

interface TownWorkDonorRecordRepository : JpaRepository<TownWorkDonorRecord, TownWorkDonorRecord.Key> {

  @Transactional
  fun deleteAllByIdSettlement(settlement: Int)
}
