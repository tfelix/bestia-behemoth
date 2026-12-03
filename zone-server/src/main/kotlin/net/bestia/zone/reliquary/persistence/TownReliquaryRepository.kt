package net.bestia.zone.reliquary.persistence

import jakarta.persistence.LockModeType
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param

interface TownReliquaryRepository : JpaRepository<TownReliquary, Int> {

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select r from TownReliquary r where r.settlement = :settlement")
  fun findByIdForUpdate(@Param("settlement") settlement: Int): TownReliquary?
}
