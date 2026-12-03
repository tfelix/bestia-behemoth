package net.bestia.zone.treasure.persistence

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param

interface RelicRecordRepository : JpaRepository<RelicRecord, Long> {

  fun findFirstByArtifact(artifact: Int): RelicRecord?

  /** A master who holds a copy, worn or not. */
  interface Holder {
    val masterId: Long
    val name: String
  }

  @Query(
    "SELECT m.id AS masterId, m.name AS name FROM Master m, ContainerSlot s " +
      "WHERE s.container = m.container AND s.itemInstance.id = :copy"
  )
  fun masterHolding(@Param("copy") copy: Long): Holder?

  @Query(
    "SELECT b.master.id AS masterId, b.master.name AS name FROM PlayerBestia b, ContainerSlot s " +
      "WHERE s.container = b.container AND s.itemInstance.id = :copy"
  )
  fun bestiaOwnerHolding(@Param("copy") copy: Long): Holder?
}
