package net.bestia.zone.worldevent.persistence

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.transaction.annotation.Transactional

interface StoredSealStoneRepository : JpaRepository<StoredSealStone, Long> {

  @Transactional
  @Modifying
  @Query("delete from StoredSealStone s where s.x = :x and s.y = :y and s.z = :z")
  fun deleteAt(@Param("x") x: Long, @Param("y") y: Long, @Param("z") z: Long): Int
}
